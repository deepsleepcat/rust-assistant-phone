package cn.deepsleepcat.workshop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 项目相对路径规则与文件管理保护。非法输入抛出 [ModStoreException]，消息直接展示给用户。 */
object ProjectRules {

    /** 单次导入的上限：32 MiB。 */
    const val MAX_IMPORT_BYTES: Long = 32L * 1024 * 1024

    private const val MAX_SEGMENT = 120
    private val EDITABLE_EXTENSIONS = setOf("txt", "ini", "template")
    private val FORBIDDEN = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    /** 校验单段名称（不含路径分隔符），返回去除首尾空白后的结果。 */
    fun validateSegment(raw: String): String {
        val name = raw.trim()
        if (name.isEmpty()) throw ModStoreException("名称不能为空")
        if (name == "." || name == "..") throw ModStoreException("名称不合法")
        if (name.length > MAX_SEGMENT) throw ModStoreException("名称不能超过 $MAX_SEGMENT 个字符")
        if (FORBIDDEN.containsMatchIn(name)) throw ModStoreException("名称不能包含 / \\ : * ? \" < > | 或控制字符")
        return name
    }

    /** 校验项目相对的完整路径，返回规范化结果（去掉首尾 /）。 */
    fun normalizePath(raw: String): String {
        val segments = raw.trim().trim('/').split('/')
        if (segments.any { it.isEmpty() }) throw ModStoreException("路径不合法")
        return segments.joinToString("/") { validateSegment(it) }
    }

    fun join(folder: String, name: String): String = if (folder.isEmpty()) name else "$folder/$name"

    fun parentOf(path: String): String = path.substringBeforeLast('/', "")

    fun nameOf(path: String): String = path.substringAfterLast('/')

    fun isEditable(path: String): Boolean =
        nameOf(path).substringAfterLast('.', "").lowercase() in EDITABLE_EXTENSIONS

    /** 新建文件时补全扩展名；用户已写入可编辑扩展名则保持不变。 */
    fun withExtension(name: String, ext: String): String {
        val lower = name.lowercase()
        return if (lower.endsWith(ext) || EDITABLE_EXTENSIONS.any { lower.endsWith(".$it") }) name else name + ext
    }

    /** 被移动、复制、重命名或删除的源：根 mod-info.txt 受保护，根目录本身不可操作。 */
    fun guardSource(path: String) {
        if (path.isEmpty()) throw ModStoreException("不能操作项目根目录")
        if (path == ModStore.MOD_INFO_NAME) throw ModStoreException("mod-info.txt 受保护，不能修改或删除")
    }

    /** 新建、移动、复制、重命名的目标：不能覆盖或占用受保护的根文件。 */
    fun guardTarget(path: String) {
        if (path.isEmpty()) throw ModStoreException("目标路径不能为空")
        if (path == ModStore.MOD_INFO_NAME) throw ModStoreException("该名称已被项目保留")
    }

    /** 禁止把目录移动或复制到它自身或其子目录之内。 */
    fun guardMove(source: String, target: String) {
        if (target == source || target.startsWith("$source/")) {
            throw ModStoreException("不能移动或复制到自身内部")
        }
    }
}

/** 原创非战斗采集车模板，不引用任何既有单位。 */
object ProjectTemplates {
    /** 随应用内置的采集车图片；新建模板时自动导入到同目录。 */
    const val CART_IMAGE = "cart.png"

    /**
     * 生成模板。[name] 必须在整个模组内唯一，由 [uniqueName] 从文件路径派生。
     */
    fun unitIni(name: String): String = """
        # 原创非战斗单位：采集车。
        # 每个单位的 [core] name 必须在整个模组内唯一，本模板已按文件路径生成；若复制或新建其他单位，请改成新的 name。
        # 图片：已自动导入同目录的 cart.png，可替换为你自己的同名图片；如需其他图片，修改 [graphics] image。
        [core]
        name=$name
        displayText=原创采集车
        class=CustomUnitMetadata
        price=120
        maxHp=80
        mass=1200
        techLevel=1
        buildSpeed=1.0
        radius=16
        displayRadius=18
        isBio=false

        [graphics]
        total_frames=1
        image=cart.png

        [attack]
        canAttack=false
        canAttackFlyingUnits=false
        canAttackLandUnits=false
        canAttackUnderwaterUnits=false

        [movement]
        movementType=LAND
        moveSpeed=2.0
        moveAccelerationSpeed=1.0
        moveDecelerationSpeed=1.0
        maxTurnSpeed=3.0
    """.trimIndent() + "\n"

    /**
     * 由项目相对路径派生唯一的 ASCII 单位名：`workshop_cart_<文件名>_<路径哈希前8位>`。
     * 同一路径始终得到同一名称；不同路径因哈希不同而不冲突。
     */
    fun uniqueName(path: String): String {
        val stem = ProjectRules.nameOf(path).substringBeforeLast('.')
        val ascii = stem.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '_' }
            .joinToString("").trim('_').ifEmpty { "unit" }
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
        val hash = digest.take(4).joinToString("") { "%02x".format(it) }
        return "workshop_cart_${ascii}_$hash"
    }
}

private enum class FileAction { RENAME, MOVE, COPY, DELETE }

private fun formatSize(bytes: Long): String = when {
    bytes < 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

/**
 * 项目文件管理界面：素色列表，支持进入文件夹、返回、搜索当前目录、新建、导入、
 * 文件菜单（重命名 / 移动 / 复制 / 删除）与导出。mod-info.txt 受保护，不显示修改菜单。
 * 文本、ini 与模板文件由外层交给 [BilingualEditor] 打开。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectBrowser(
    state: BrowserState,
    projectTitle: String,
    onOpen: (ProjectEntry) -> Unit,
    onBack: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateFile: (name: String, ini: Boolean) -> Unit,
    onImport: () -> Unit,
    onRename: (ProjectEntry, String) -> Unit,
    onMove: (ProjectEntry, String) -> Unit,
    onCopy: (ProjectEntry, String) -> Unit,
    onDelete: (ProjectEntry) -> Unit,
    onExport: () -> Unit,
) {
    // 搜索状态按项目与目录分别保存，切换目录后不会带着上一层的关键字显示空白列表。
    var searchOpen by rememberSaveable(state.projectId, state.folder) { mutableStateOf(false) }
    var query by rememberSaveable(state.projectId, state.folder) { mutableStateOf("") }
    var addMenu by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var newFileIni by remember { mutableStateOf<Boolean?>(null) }
    var action by remember { mutableStateOf<Pair<FileAction, ProjectEntry>?>(null) }

    val keyword = query.trim()
    val visible = if (keyword.isEmpty()) state.entries else state.entries.filter {
        ProjectRules.nameOf(it.path).contains(keyword, ignoreCase = true)
    }
    val crumb = if (state.folder.isEmpty()) "根目录" else "根目录 / ${state.folder.replace("/", " / ")}"

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (state.folder.isEmpty()) projectTitle else ProjectRules.nameOf(state.folder),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    crumb,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = {
                if (searchOpen) {
                    searchOpen = false
                    query = ""
                } else {
                    searchOpen = true
                }
            }) {
                Icon(Icons.Filled.Search, contentDescription = "搜索当前目录")
            }
            Box {
                IconButton(onClick = { addMenu = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "新建或导入")
                }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(text = { Text("新建文件夹") }, onClick = {
                        addMenu = false
                        newFolder = true
                    })
                    DropdownMenuItem(text = { Text("新建文本 (.txt)") }, onClick = {
                        addMenu = false
                        newFileIni = false
                    })
                    DropdownMenuItem(text = { Text("新建单位模板 (.ini)") }, onClick = {
                        addMenu = false
                        newFileIni = true
                    })
                    DropdownMenuItem(text = { Text("导入文件到此目录") }, onClick = {
                        addMenu = false
                        onImport()
                    })
                }
            }
            TextButton(onClick = onExport) { Text("导出") }
        }

        if (searchOpen) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                singleLine = true,
                placeholder = { Text("搜索当前目录") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = {
                        searchOpen = false
                        query = ""
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭搜索")
                    }
                },
            )
        }

        if (state.loading) {
            Text(
                "加载中…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        when {
            visible.isEmpty() -> Text(
                if (keyword.isEmpty()) "此目录为空" else "没有匹配的文件",
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
            ) {
                items(visible, key = { it.path }) { entry ->
                    EntryRow(
                        entry = entry,
                        onOpen = { onOpen(entry) },
                        onAction = { action = it to entry },
                    )
                }
            }
        }
    }

    if (newFolder) {
        NameDialog(
            title = "新建文件夹",
            label = "文件夹名称",
            initial = "",
            check = { ProjectRules.validateSegment(it) },
            onDismiss = { newFolder = false },
            onConfirm = {
                newFolder = false
                onCreateFolder(it)
            },
        )
    }

    newFileIni?.let { ini ->
        NameDialog(
            title = if (ini) "新建单位模板 (.ini)" else "新建文本 (.txt)",
            label = "文件名",
            initial = "",
            hint = if (ini) {
                "原创采集车模板。会自动导入同目录的 cart.png，已存在则直接复用；同名文件会报错。可替换 cart.png 为自己的图片，每个单位的 name 需唯一。"
            } else {
                "不能包含 / \\ : * ? \" < > |"
            },
            check = { ProjectRules.validateSegment(it) },
            onDismiss = { newFileIni = null },
            onConfirm = {
                newFileIni = null
                onCreateFile(it, ini)
            },
        )
    }

    action?.let { (kind, entry) ->
        when (kind) {
            FileAction.RENAME -> NameDialog(
                title = "重命名",
                label = "新名称",
                initial = ProjectRules.nameOf(entry.path),
                check = { ProjectRules.validateSegment(it) },
                onDismiss = { action = null },
                onConfirm = {
                    action = null
                    onRename(entry, it)
                },
            )
            FileAction.MOVE, FileAction.COPY -> PathDialog(
                title = if (kind == FileAction.MOVE) "移动到" else "复制到",
                initial = entry.path,
                onDismiss = { action = null },
                onConfirm = {
                    action = null
                    if (kind == FileAction.MOVE) onMove(entry, it) else onCopy(entry, it)
                },
            )
            FileAction.DELETE -> AlertDialog(
                onDismissRequest = { action = null },
                title = { Text("删除") },
                text = {
                    Text(
                        if (entry.directory) "确定删除文件夹「${ProjectRules.nameOf(entry.path)}」及其全部内容？"
                        else "确定删除「${ProjectRules.nameOf(entry.path)}」？",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        action = null
                        onDelete(entry)
                    }) { Text("删除") }
                },
                dismissButton = { TextButton(onClick = { action = null }) { Text("取消") } },
            )
        }
    }
}

@Composable
private fun EntryRow(
    entry: ProjectEntry,
    onOpen: () -> Unit,
    onAction: (FileAction) -> Unit,
) {
    val protected = entry.path == ModStore.MOD_INFO_NAME
    var menuOpen by remember { mutableStateOf(false) }
    val subtitle = when {
        entry.directory -> "文件夹"
        protected -> "受保护 · ${formatSize(entry.size)}"
        ProjectRules.isEditable(entry.path) -> "可编辑 · ${formatSize(entry.size)}"
        else -> formatSize(entry.size)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                ProjectRules.nameOf(entry.path) + if (entry.directory) "/" else "",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!protected) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "文件操作")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("重命名") }, onClick = {
                        menuOpen = false
                        onAction(FileAction.RENAME)
                    })
                    DropdownMenuItem(text = { Text("移动到…") }, onClick = {
                        menuOpen = false
                        onAction(FileAction.MOVE)
                    })
                    DropdownMenuItem(text = { Text("复制到…") }, onClick = {
                        menuOpen = false
                        onAction(FileAction.COPY)
                    })
                    DropdownMenuItem(text = { Text("删除") }, onClick = {
                        menuOpen = false
                        onAction(FileAction.DELETE)
                    })
                }
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

/** 单段名称输入框，[check] 返回规范化名称；非法时显示错误并禁用确认。[hint] 为未出错时的辅助说明。 */
@Composable
private fun NameDialog(
    title: String,
    label: String,
    initial: String,
    hint: String = "不能包含 / \\ : * ? \" < > |",
    check: (String) -> String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val error = if (text.isBlank()) null else runCatching { check(text) }.exceptionOrNull()?.message
    val canConfirm = text.isNotBlank() && error == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                isError = error != null,
                supportingText = { Text(error ?: hint) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(check(text)) }, enabled = canConfirm) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 项目内完整路径输入框（用于移动与复制），规则与 [ProjectRules.normalizePath] 一致。 */
@Composable
private fun PathDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val error = if (text.isBlank()) null else runCatching { ProjectRules.normalizePath(text) }.exceptionOrNull()?.message
    val canConfirm = text.isNotBlank() && error == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("项目内路径（含文件名）") },
                singleLine = true,
                isError = error != null,
                supportingText = { Text(error ?: "例如 textures/icon.png，从项目根目录开始") },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(ProjectRules.normalizePath(text)) }, enabled = canConfirm) {
                Text("确定")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
