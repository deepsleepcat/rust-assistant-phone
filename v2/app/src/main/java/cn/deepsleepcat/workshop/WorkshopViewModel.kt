package cn.deepsleepcat.workshop

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 当前打开的编辑器状态。[savedText] 是磁盘上的最近一次内容，用于判断是否有未保存改动。 */
data class EditorState(
    val id: String,
    val text: String,
    val savedText: String,
) {
    val dirty: Boolean get() = text != savedText
    val title: String get() = ModStore.parseTitle(text)
}

/**
 * 界面状态与 IO 协调。ViewModel 在旋转等配置变更中保留，编辑中的文本不会因旋转丢失。
 * 所有磁盘与 SAF 操作都在 [Dispatchers.IO] 上执行。
 */
class WorkshopViewModel(application: Application) : AndroidViewModel(application) {

    private val store by lazy { ModStore(File(application.filesDir, "mods")) }
    private val saveLock = Mutex()

    private val _projects = MutableStateFlow<List<ModInfo>>(emptyList())
    val projects: StateFlow<List<ModInfo>> = _projects.asStateFlow()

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

    fun openProject(id: String) {
        viewModelScope.launch {
            val text = runIo { store.read(id) } ?: return@launch
            _editor.value = EditorState(id = id, text = text, savedText = text)
        }
    }

    fun updateText(text: String) {
        _editor.value = _editor.value?.copy(text = text)
    }

    /** 保存当前编辑内容。成功返回 true。 */
    suspend fun saveCurrent(): Boolean = saveLock.withLock {
        val current = _editor.value ?: return false
        val text = current.text
        val ok = runIo { store.save(current.id, text) } != null
        if (ok) {
            _editor.value = _editor.value?.let { if (it.id == current.id) it.copy(savedText = text) else it }
            _messages.tryEmit("已保存")
            refresh()
        }
        ok && _editor.value?.let { it.id == current.id && !it.dirty } == true
    }

    fun save() {
        viewModelScope.launch { saveCurrent() }
    }

    /** 关闭编辑器。调用方需先处理未保存改动（保存或放弃）。 */
    fun closeEditor() {
        _editor.value = null
        refresh()
    }

    /** 导出当前打开的项目到用户选择的 [uri]。导出前先保存，保证包含最新内容。 */
    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            val current = _editor.value ?: return@launch
            if (current.dirty && !saveCurrent()) return@launch
            val id = current.id
            val ok = runIo {
                val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                    ?: throw ModStoreException("无法写入所选位置")
                out.use { store.export(id, it) }
            } != null
            if (ok) _messages.tryEmit("已导出 .rwmod 文件")
        }
    }

    /** 在后台线程执行 IO，失败时发出中文提示并返回 null。 */
    private suspend fun <T> runIo(block: () -> T): T? {
        return try {
            withContext(Dispatchers.IO) { block() }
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
