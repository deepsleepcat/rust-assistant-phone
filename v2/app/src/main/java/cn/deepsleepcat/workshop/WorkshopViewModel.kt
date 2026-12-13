package cn.deepsleepcat.workshop

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 当前打开的编辑器状态。[path] 是项目内相对路径，默认为 mod-info.txt。
 * [savedText] 是磁盘上的最近一次内容，用于判断是否有未保存改动。
 */
data class EditorState(
    val id: String,
    val text: String,
    val savedText: String,
    val path: String = ModStore.MOD_INFO_NAME,
) {
    val dirty: Boolean get() = text != savedText
    val title: String
        get() = if (path == ModStore.MOD_INFO_NAME) ModStore.parseTitle(text) else ProjectRules.nameOf(path)
}

/** 项目文件管理状态：当前项目、当前目录（项目相对路径，根为空串）及其直接子项。 */
data class BrowserState(
    val projectId: String,
    val folder: String = "",
    val entries: List<ProjectEntry> = emptyList(),
    val loading: Boolean = false,
)

/**
 * 界面状态与 IO 协调。ViewModel 在旋转等配置变更中保留，编辑中的文本不会因旋转丢失。
 * 所有磁盘与 SAF 操作通过同一把 [ioLock] 串行执行，并在 [Dispatchers.IO] 上运行。
 * 异步结果回来时会校验项目与目录，过期结果直接丢弃。
 */
class WorkshopViewModel(application: Application) : AndroidViewModel(application) {

    private val store by lazy { ModStore(File(application.filesDir, "mods")) }
    private val saveLock = Mutex()
    private val ioLock = Mutex()

    /** 每次切换目录递增；只有最新一次加载的结果会被应用。 */
    private var browseSeq = 0

    private val _projects = MutableStateFlow<List<ModInfo>>(emptyList())
    val projects: StateFlow<List<ModInfo>> = _projects.asStateFlow()

    private val _browser = MutableStateFlow<BrowserState?>(null)
    val browser: StateFlow<BrowserState?> = _browser.asStateFlow()

    private val _editor = MutableStateFlow<EditorState?>(null)
    val editor: StateFlow<EditorState?> = _editor.asStateFlow()

    private val _messages = MutableSharedFlow<String>(
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** 需要以 Snackbar 反馈给用户的消息（成功或失败）。 */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            runIo { store.list() }?.let { _projects.value = it }
        }
    }

    fun createProject(name: String) {
        viewModelScope.launch {
            val info = runIo { store.create(name) } ?: return@launch
            refresh()
            openProject(info.id)
        }
    }

    /** 打开项目的文件管理界面，定位到根目录。 */
    fun openProject(id: String) {
        _browser.value = BrowserState(projectId = id, loading = true)
        loadFolder(id, "")
    }

    /** 进入 [folder]（项目相对路径，根为空串）。 */
    fun browseTo(folder: String) {
        val b = _browser.value ?: return
        loadFolder(b.projectId, folder)
    }

    /** 返回上一级；已在根目录则关闭文件管理。返回 false 表示没有可处理的界面。 */
    fun browserBack(): Boolean {
        val b = _browser.value ?: return false
        if (b.folder.isEmpty()) closeBrowser() else browseTo(ProjectRules.parentOf(b.folder))
        return true
    }

    fun closeBrowser() {
        browseSeq += 1
        _browser.value = null
        refresh()
    }

    private fun loadFolder(id: String, folder: String) {
        browseSeq += 1
        val seq = browseSeq
        // 切换目录时立即清空旧条目，避免加载中或失败后仍展示上一层的可操作文件。
        _browser.update { cur ->
            if (cur?.projectId == id) {
                cur.copy(
                    folder = folder,
                    entries = if (cur.folder == folder) cur.entries else emptyList(),
                    loading = true,
                )
            } else {
                cur
            }
        }
        viewModelScope.launch {
            val list = runIo { store.entries(id, folder) }
            if (seq != browseSeq) return@launch
            _browser.update { cur ->
                if (cur?.projectId == id && cur.folder == folder) {
                    cur.copy(entries = list.orEmpty(), loading = false)
                } else {
                    cur
                }
            }
        }
    }

    private fun reloadBrowser() {
        val b = _browser.value ?: return
        loadFolder(b.projectId, b.folder)
    }

    /** 点击条目：目录则进入；文本、.ini 与模板进入编辑器；其他类型只提示。 */
    fun openEntry(entry: ProjectEntry) {
        val b = _browser.value ?: return
        if (entry.directory) {
            browseTo(entry.path)
            return
        }
        if (!ProjectRules.isEditable(entry.path)) {
            _messages.tryEmit("该类型不支持在应用内编辑")
            return
        }
        val seq = browseSeq
        viewModelScope.launch {
            val text = runIo { store.readFile(b.projectId, entry.path) } ?: return@launch
            // 读取期间若已返回、切换目录或项目，则丢弃这次结果，只让最后一次点击生效。
            val now = _browser.value
            if (seq != browseSeq || now == null || now.projectId != b.projectId || now.folder != b.folder) {
                return@launch
            }
            _editor.value = EditorState(id = b.projectId, text = text, savedText = text, path = entry.path)
        }
    }

    fun updateText(text: String) {
        _editor.value = _editor.value?.copy(text = text)
    }

    /** 保存当前编辑内容，编辑器保持打开。成功返回 true。 */
    suspend fun saveCurrent(): Boolean = saveLock.withLock {
        val current = _editor.value ?: return false
        val text = current.text
        val ok = runIo {
            if (current.path == ModStore.MOD_INFO_NAME) {
                store.save(current.id, text)
            } else {
                store.saveFile(current.id, current.path, text)
            }
        } != null
        if (ok) {
            _editor.value = _editor.value?.let {
                if (it.id == current.id && it.path == current.path) it.copy(savedText = text) else it
            }
            _messages.tryEmit("已保存")
            refresh()
        }
        ok && _editor.value?.let { it.id == current.id && it.path == current.path && !it.dirty } == true
    }

    fun save() {
        viewModelScope.launch { saveCurrent() }
    }

    /** 关闭编辑器，回到打开它之前的目录。调用方需先处理未保存改动（保存或放弃）。 */
    fun closeEditor() {
        _editor.value = null
        refresh()
        reloadBrowser()
    }

    /** 在当前目录执行一次文件操作；成功后提示并刷新目录。 */
    private fun browserOp(message: String, block: suspend (projectId: String, folder: String) -> Unit) {
        val b = _browser.value ?: return
        viewModelScope.launch {
            val ok = runIo { block(b.projectId, b.folder) } != null
            if (ok) _messages.tryEmit(message)
            if (ok && _browser.value?.projectId == b.projectId) reloadBrowser()
        }
    }

    fun createFolder(name: String) = browserOp("已新建文件夹") { id, folder ->
        val path = ProjectRules.join(folder, ProjectRules.validateSegment(name))
        ProjectRules.guardTarget(path)
        store.createFolder(id, path)
    }

    /**
     * 新建文本（.txt）或 .ini 原创采集车模板。
     * 模板会自动把内置 cart.png 导入同目录：已存在则复用、绝不覆盖；同名模板文件则报错。
     */
    fun createFile(name: String, ini: Boolean) =
        browserOp(if (ini) "已新建单位模板" else "已新建文本") { id, folder ->
            val ext = if (ini) ".ini" else ".txt"
            val path = ProjectRules.join(folder, ProjectRules.withExtension(ProjectRules.validateSegment(name), ext))
            ProjectRules.guardTarget(path)
            if (!ini) {
                store.createFile(id, path, "")
            } else {
                val siblings = store.entries(id, folder)
                if (siblings.any { it.path == path }) {
                    throw ModStoreException("同名文件已存在：${ProjectRules.nameOf(path)}")
                }
                val cartPath = ProjectRules.join(folder, ProjectTemplates.CART_IMAGE)
                val existingCart = siblings.firstOrNull { it.path == cartPath }
                when {
                    existingCart == null -> {
                        val asset = try {
                            getApplication<Application>().assets.open(ProjectTemplates.CART_IMAGE)
                        } catch (e: IOException) {
                            throw ModStoreException("缺少内置 ${ProjectTemplates.CART_IMAGE} 资源")
                        }
                        asset.use { store.importFile(id, cartPath, it) }
                    }
                    // 同名目录会让模板引用失效，明确拒绝，不复用。
                    existingCart.directory ->
                        throw ModStoreException("已存在同名文件夹 ${ProjectTemplates.CART_IMAGE}，请先改名或删除")
                    else -> Unit // 已有同名图片文件：直接复用，不覆盖。
                }
                store.createFile(id, path, ProjectTemplates.unitIni(ProjectTemplates.uniqueName(path)))
            }
        }

    /** SAF 导入：把 [uri] 指向的资源（图片、声音等）复制到当前目录，限 32 MiB。 */
    fun importFromUri(uri: Uri) = browserOp("已导入") { id, folder ->
        val (displayName, size) = queryMeta(uri)
        if (size > ProjectRules.MAX_IMPORT_BYTES) throw ModStoreException("文件超过 32 MiB，无法导入")
        val path = ProjectRules.join(folder, ProjectRules.validateSegment(displayName ?: "imported_file"))
        ProjectRules.guardTarget(path)
        val input = getApplication<Application>().contentResolver.openInputStream(uri)
            ?: throw ModStoreException("无法读取所选文件")
        input.use { store.importFile(id, path, it) }
    }

    /** 重命名：保持在原目录，新名称只允许单段。 */
    fun rename(entry: ProjectEntry, newName: String) = browserOp("已重命名") { id, _ ->
        ProjectRules.guardSource(entry.path)
        val target = ProjectRules.join(ProjectRules.parentOf(entry.path), ProjectRules.validateSegment(newName))
        ProjectRules.guardTarget(target)
        store.moveEntry(id, entry.path, target)
    }

    /** 移动到 [target]（项目相对的完整路径）。 */
    fun moveTo(entry: ProjectEntry, target: String) = browserOp("已移动") { id, _ ->
        ProjectRules.guardSource(entry.path)
        val to = ProjectRules.normalizePath(target)
        ProjectRules.guardTarget(to)
        ProjectRules.guardMove(entry.path, to)
        store.moveEntry(id, entry.path, to)
    }

    /** 复制到 [target]（项目相对的完整路径）。 */
    fun copyTo(entry: ProjectEntry, target: String) = browserOp("已复制") { id, _ ->
        ProjectRules.guardSource(entry.path)
        val to = ProjectRules.normalizePath(target)
        ProjectRules.guardTarget(to)
        ProjectRules.guardMove(entry.path, to)
        store.copyEntry(id, entry.path, to)
    }

    fun delete(entry: ProjectEntry) = browserOp("已删除") { id, _ ->
        ProjectRules.guardSource(entry.path)
        store.deleteEntry(id, entry.path)
    }

    /**
     * 导出整个项目到用户选择的 [uri]。若编辑器有未保存改动，先保存，保证导出内容最新。
     */
    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            val current = _editor.value
            if (current != null && current.dirty && !saveCurrent()) return@launch
            val id = _browser.value?.projectId ?: current?.id ?: return@launch
            val ok = runIo {
                val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                    ?: throw ModStoreException("无法写入所选位置")
                out.use { store.export(id, it) }
            } != null
            if (ok) _messages.tryEmit("已导出 .rwmod 文件")
        }
    }

    /** 读取 SAF 文件的显示名与大小；未知时分别为 null 与 -1。 */
    private fun queryMeta(uri: Uri): Pair<String?, Long> {
        val resolver = getApplication<Application>().contentResolver
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                    return name to size
                }
            }
        return null to -1L
    }

    /** 在后台线程串行执行 IO，失败时发出中文提示并返回 null。 */
    private suspend fun <T> runIo(block: suspend () -> T): T? {
        return try {
            ioLock.withLock { withContext(Dispatchers.IO) { block() } }
        } catch (e: ModStoreException) {
            _messages.tryEmit(e.message ?: "操作失败")
            null
        } catch (e: IOException) {
            _messages.tryEmit("操作失败，请检查存储空间后重试")
            null
        } catch (e: SecurityException) {
            _messages.tryEmit("没有权限访问所选位置")
            null
        }
    }
}
