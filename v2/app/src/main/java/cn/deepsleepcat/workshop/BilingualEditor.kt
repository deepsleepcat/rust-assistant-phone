package cn.deepsleepcat.workshop

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// 常量与偏好
// ---------------------------------------------------------------------------

private const val PREFS_NAME = "bilingual_editor"
private const val PREF_DISPLAY_MODE = "display_mode"

/** 超过该字符数的源码行，行内说明会放到下方，避免挤压代码。 */
private const val LONG_LINE_THRESHOLD = 28

/** 表单模式下展示的字段，顺序即界面顺序。 */
private val FORM_KEYS = listOf("title", "description", "author", "minVersion", "version")

/** 工具条上的常用符号，点击后插入到当前行光标处。 */
private val QUICK_SYMBOLS = listOf(
    "=", ":", "[", "]", "#", "\"", "'", ",", ".", "-", "_", "/", "\\", " ", "{", "}", "(", ")", "|", "*", "+",
)

private val NEWLINE_REGEX = Regex("\r\n|\r|\n")

/**
 * 只收集 [mod] 段内已存在的字段键（段头本身记为 "mod"）。
 * 其他段（如 [other]）中的同名键不会被计入，避免误判为“已有”。
 */
private fun existingModKeys(text: String): Set<String> {
    val keys = mutableSetOf<String>()
    var inMod = false
    for (line in text.lines()) {
        val trimmed = line.trim()
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            inMod = trimmed.lowercase() == "[mod]"
            if (inMod) keys.add("mod")
            continue
        }
        if (inMod) ModFields.forLine(line)?.let { keys.add(it.key) }
    }
    return keys
}

/** 源码显示方式：行内双语（默认）、上下双语、纯源码。 */
enum class SourceDisplayMode(val label: String) {
    INLINE("行内双语"),
    STACKED("上下双语"),
    SOURCE_ONLY("纯源码"),
}

private enum class PaneMode { SOURCE, FORM }

private fun loadDisplayMode(context: Context): SourceDisplayMode {
    val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(PREF_DISPLAY_MODE, null)
    return SourceDisplayMode.values().firstOrNull { it.name == saved } ?: SourceDisplayMode.INLINE
}

private fun saveDisplayMode(context: Context, mode: SourceDisplayMode) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_DISPLAY_MODE, mode.name)
        .apply()
}

// ---------------------------------------------------------------------------
// 行模型：源码按行拆成若干 BasicTextField，每行独立焦点与光标
// ---------------------------------------------------------------------------

private class LineRow(val id: Long, initial: TextFieldValue) {
    var value by mutableStateOf(initial)
    val focusRequester = FocusRequester()
}

private class LinesState {
    val rows = mutableStateListOf<LineRow>()
    private var nextId = 0L

    fun newRow(text: String, caret: Int = text.length): LineRow =
        LineRow(nextId++, TextFieldValue(text, TextRange(caret.coerceIn(0, text.length))))

    fun reset(text: String) {
        rows.clear()
        text.split('\n').forEach { rows.add(newRow(it)) }
    }

    fun text(): String = rows.joinToString("\n") { it.value.text }

    /** 通过稳定的行 id 查找下标；找不到返回 -1。所有异步回调都应使用 id，而不是缓存的下标。 */
    fun indexOf(id: Long?): Int = if (id == null) -1 else rows.indexOfFirst { it.id == id }

    fun rowById(id: Long?): LineRow? = if (id == null) null else rows.firstOrNull { it.id == id }
}

// ---------------------------------------------------------------------------
// 对外入口
// ---------------------------------------------------------------------------

/**
 * 双语模组编辑器。由外层 Scaffold 传入已经 padding 的内容区域，系统返回与未保存确认由外部处理。
 *
 * - 源码 / 表单两个等宽标签切换；源码支持行内双语、上下双语、纯源码（SharedPreferences 记忆）。
 * - 源码逐行编辑：回车或粘贴多行会拆成新行，行首退格与上一行合并；底部有符号条、添加一行、删除行。
 * - 字段说明与速查依赖 [ModFields]，本文件不实现字段定义。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BilingualEditor(
    editor: EditorState,
    onTextChange: (String) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var paneMode by rememberSaveable { mutableStateOf(PaneMode.SOURCE) }
    var displayMode by remember { mutableStateOf(loadDisplayMode(context)) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var helpField by remember { mutableStateOf<ModField?>(null) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }

    val lines = remember { LinesState() }
    var focusedId by remember { mutableStateOf<Long?>(null) }
    var pendingFocusId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()

    // 外部文本变化（表单编辑、速查插入、打开其他项目）时同步到行模型；
    // 自身编辑回写的文本与行模型一致，不会重建行，从而保留光标。
    LaunchedEffect(editor.text) {
        if (lines.rows.isEmpty() || lines.text() != editor.text) lines.reset(editor.text)
    }

    LaunchedEffect(pendingFocusId) {
        val id = pendingFocusId ?: return@LaunchedEffect
        val index = lines.indexOf(id)
        if (index >= 0) listState.animateScrollToItem(index)
        // 滚动之后按 id 重新取行，避免使用滚动前缓存的下标。
        lines.rowById(id)?.let { row -> runCatching { row.focusRequester.requestFocus() } }
        pendingFocusId = null
    }

    fun commit() = onTextChange(lines.text())

    fun focusedRowOrNull(): LineRow? = lines.rowById(focusedId)

    fun appendLine() {
        val row = lines.newRow("")
        lines.rows.add(row)
        pendingFocusId = row.id
        commit()
    }

    /** 在当前焦点行的光标处插入文本（符号条使用）。没有焦点行时不做任何事。 */
    fun insertAtCursor(s: String) {
        val row = focusedRowOrNull() ?: return
        val t = row.value.text
        val start = minOf(row.value.selection.start, row.value.selection.end).coerceIn(0, t.length)
        val end = maxOf(row.value.selection.start, row.value.selection.end).coerceIn(0, t.length)
        row.value = TextFieldValue(t.substring(0, start) + s + t.substring(end), TextRange(start + s.length))
        pendingFocusId = row.id
        commit()
    }

    fun deleteLineById(id: Long) {
        val index = lines.indexOf(id)
        if (index < 0) return
        if (lines.rows.size == 1) {
            lines.rows[0].value = TextFieldValue("")
            pendingFocusId = lines.rows[0].id
        } else {
            lines.rows.removeAt(index)
            pendingFocusId = lines.rows[maxOf(0, index - 1)].id
        }
        commit()
    }

    /** 删除焦点行：空行直接删除，非空行先弹出确认。没有焦点时不删除。 */
    fun requestDeleteFocused() {
        val row = focusedRowOrNull() ?: return
        if (row.value.text.isBlank()) deleteLineById(row.id) else pendingDeleteId = row.id
    }

    fun mergeWithPrevious(id: Long) {
        val index = lines.indexOf(id)
        if (index <= 0) return
        val prev = lines.rows[index - 1]
        val current = lines.rows[index]
        val joinAt = prev.value.text.length
        prev.value = TextFieldValue(prev.value.text + current.value.text, TextRange(joinAt))
        lines.rows.removeAt(index)
        pendingFocusId = prev.id
        commit()
    }

    fun onRowChange(id: Long, newValue: TextFieldValue) {
        val index = lines.indexOf(id)
        if (index < 0) return
        val row = lines.rows[index]
        if (!newValue.text.contains('\n')) {
            row.value = newValue
            commit()
            return
        }
        // 回车或多行粘贴：按换行拆分，光标落在插入后光标所在的那一行。
        val parts = newValue.text.split('\n')
        val caret = newValue.selection.end.coerceIn(0, newValue.text.length)
        val before = newValue.text.substring(0, caret)
        val caretPart = before.count { it == '\n' }.coerceAtMost(parts.lastIndex)
        val caretCol = before.length - (before.lastIndexOf('\n') + 1)

        row.value = TextFieldValue(
            parts[0],
            TextRange(if (caretPart == 0) caretCol.coerceIn(0, parts[0].length) else parts[0].length),
        )
        val added = (1..parts.lastIndex).map { i ->
            lines.newRow(parts[i], if (i == caretPart) caretCol else parts[i].length)
        }
        lines.rows.addAll(index + 1, added)
        pendingFocusId = if (caretPart == 0) row.id else added[caretPart - 1].id
        commit()
    }

    /** 插入缺失字段；已存在的字段绝不覆盖。[mod] 段只补段头，不写成 mod=[mod]。 */
    fun insertField(field: ModField) {
        if (field.key in existingModKeys(editor.text)) return
        val newText = if (field.key == "mod") {
            ModFields.set(editor.text, "mod", "")
        } else {
            ModFields.set(editor.text, field.key, field.example)
        }
        onTextChange(newText)
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        editor.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "mod-info.txt${if (editor.dirty) " · 未保存" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            actions = {
                TextButton(onClick = onSave, enabled = editor.dirty) { Text("保存") }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("复制完整源码") },
                            onClick = {
                                clipboard.setText(AnnotatedString(editor.text))
                                menuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("打包导出 .rwmod") },
                            onClick = {
                                menuOpen = false
                                onExport()
                            },
                        )
                    }
                }
            },
        )

        TabRow(selectedTabIndex = if (paneMode == PaneMode.SOURCE) 0 else 1) {
            Tab(
                selected = paneMode == PaneMode.SOURCE,
                onClick = { paneMode = PaneMode.SOURCE },
                text = { Text("源码") },
            )
            Tab(
                selected = paneMode == PaneMode.FORM,
                onClick = { paneMode = PaneMode.FORM },
                text = { Text("表单") },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (paneMode == PaneMode.SOURCE) {
                DisplayModeDropdown(
                    mode = displayMode,
                    onSelect = {
                        displayMode = it
                        saveDisplayMode(context, it)
                    },
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showSearch = true }) {
                Icon(Icons.Filled.Search, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("字段速查")
            }
        }

        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (paneMode) {
                PaneMode.SOURCE -> SourcePane(
                    lines = lines,
                    mode = displayMode,
                    listState = listState,
                    onFocused = { focusedId = it },
                    onValueChange = { id, value -> onRowChange(id, value) },
                    onBackspaceAtStart = { id -> mergeWithPrevious(id) },
                    onHelp = { helpField = it },
                )
                PaneMode.FORM -> FormPane(
                    text = editor.text,
                    onTextChange = onTextChange,
                )
            }
        }

        if (paneMode == PaneMode.SOURCE) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(QUICK_SYMBOLS) { symbol ->
                    TextButton(onClick = { insertAtCursor(symbol) }) {
                        Text(
                            if (symbol == " ") "空格" else symbol,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { appendLine() }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("添加一行")
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { requestDeleteFocused() },
                    enabled = focusedRowOrNull() != null,
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("删除行")
                }
            }
        }
    }

    if (showSearch) {
        FieldSearchDialog(
            text = editor.text,
            onInsert = { field ->
                insertField(field)
                showSearch = false
            },
            onShowHelp = { helpField = it },
            onDismiss = { showSearch = false },
        )
    }

    helpField?.let { field ->
        AlertDialog(
            onDismissRequest = { helpField = null },
            title = { Text("${field.label}（${field.key}）") },
            text = {
                Column {
                    Text(field.help)
                    Spacer(Modifier.height(8.dp))
                    Text(if (field.key == "mod") "示例：[mod]" else "示例：${field.key}=${field.example}")
                }
            },
            confirmButton = { TextButton(onClick = { helpField = null }) { Text("知道了") } },
        )
    }

    pendingDeleteId?.let { id ->
        val rowText = lines.rowById(id)?.value?.text.orEmpty()
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("删除这一行？") },
            text = { Text(rowText) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteId = null
                    deleteLineById(id)
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteId = null }) { Text("取消") } },
        )
    }
}

// ---------------------------------------------------------------------------
// 显示方式下拉
// ---------------------------------------------------------------------------

@Composable
private fun DisplayModeDropdown(
    mode: SourceDisplayMode,
    onSelect: (SourceDisplayMode) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("${mode.label} ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SourceDisplayMode.values().forEach { option ->
                DropdownMenuItem(
                    text = { Text((if (option == mode) "✓ " else "") + option.label) },
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 源码面板
// ---------------------------------------------------------------------------

@Composable
private fun SourcePane(
    lines: LinesState,
    mode: SourceDisplayMode,
    listState: LazyListState,
    onFocused: (Long) -> Unit,
    onValueChange: (Long, TextFieldValue) -> Unit,
    onBackspaceAtStart: (Long) -> Unit,
    onHelp: (ModField) -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        itemsIndexed(lines.rows, key = { _, row -> row.id }) { index, row ->
            SourceLineRow(
                number = index + 1,
                row = row,
                mode = mode,
                onFocused = { onFocused(row.id) },
                onValueChange = { onValueChange(row.id, it) },
                onBackspaceAtStart = { onBackspaceAtStart(row.id) },
                onHelp = onHelp,
            )
        }
    }
}

@Composable
private fun SourceLineRow(
    number: Int,
    row: LineRow,
    mode: SourceDisplayMode,
    onFocused: () -> Unit,
    onValueChange: (TextFieldValue) -> Unit,
    onBackspaceAtStart: () -> Unit,
    onHelp: (ModField) -> Unit,
) {
    val text = row.value.text
    val field = ModFields.forLine(text)
    val isLong = text.length > LONG_LINE_THRESHOLD
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val showInline = mode == SourceDisplayMode.INLINE && !isLong
    val showBelow = mode == SourceDisplayMode.STACKED || (mode == SourceDisplayMode.INLINE && isLong)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = number.toString(),
                modifier = Modifier
                    .width(40.dp)
                    .padding(top = 10.dp),
                textAlign = TextAlign.End,
                style = MaterialTheme.typography.labelSmall,
                color = grey,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = row.value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(row.focusRequester)
                    .onFocusChanged { if (it.isFocused) onFocused() }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            event.key == Key.Backspace &&
                            row.value.selection.collapsed &&
                            row.value.selection.start == 0
                        ) {
                            onBackspaceAtStart()
                            true
                        } else {
                            false
                        }
                    }
                    .padding(vertical = 8.dp),
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions.Default,
                singleLine = false,
            )
            val inlineField = field
            if (showInline && inlineField != null) {
                Text(
                    text = inlineField.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = grey,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(start = 8.dp, top = 10.dp)
                        .clickable { onHelp(inlineField) },
                )
            }
        }
        val belowField = field
        if (showBelow && belowField != null) {
            Text(
                text = belowField.label,
                style = MaterialTheme.typography.bodySmall,
                color = grey,
                modifier = Modifier
                    .padding(start = 48.dp, bottom = 4.dp)
                    .clickable { onHelp(belowField) },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 表单面板
// ---------------------------------------------------------------------------

@Composable
private fun FormPane(
    text: String,
    onTextChange: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(FORM_KEYS) { key ->
            val field = ModFields.all.firstOrNull { it.key == key }
            FormFieldRow(
                fieldKey = key,
                label = field?.label ?: key,
                help = field?.help.orEmpty(),
                example = field?.example.orEmpty(),
                value = ModFields.value(text, key),
                multiline = key == "description",
                onValueChange = { onTextChange(ModFields.set(text, key, it)) },
            )
        }
    }
}

@Composable
private fun FormFieldRow(
    fieldKey: String,
    label: String,
    help: String,
    example: String,
    value: String,
    multiline: Boolean,
    onValueChange: (String) -> Unit,
) {
    var expanded by rememberSaveable(fieldKey) { mutableStateOf(false) }
    // 本地编辑态：输入中的空格不会因 ModFields.set 的去除首尾空白而被吞掉。
    var local by remember(fieldKey) { mutableStateOf(value) }
    LaunchedEffect(value) {
        // 仅当外部值真正变化（而非仅空白差异）时才同步到本地。
        if (value != local.trim()) local = value
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = local,
            onValueChange = { raw ->
                // 表单值不允许换行：粘贴或回车产生的换行统一变为空格，再同步本地与模型。
                val flat = raw.replace(NEWLINE_REGEX, " ")
                local = flat
                onValueChange(flat)
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("$label  ($fieldKey)") },
            singleLine = !multiline,
            minLines = if (multiline) 3 else 1,
            trailingIcon = {
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(Icons.Filled.Info, contentDescription = "说明")
                }
            },
        )
        if (expanded) {
            Text(
                text = help,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
            Text(
                text = "示例：$fieldKey=$example",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 字段速查对话框（中英文搜索，插入后自动关闭）
// ---------------------------------------------------------------------------

@Composable
private fun FieldSearchDialog(
    text: String,
    onInsert: (ModField) -> Unit,
    onShowHelp: (ModField) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val results = if (query.isBlank()) ModFields.all else ModFields.search(query)
    val existingKeys = remember(text) { existingModKeys(text) }
    val grey = MaterialTheme.colorScheme.onSurfaceVariant

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("字段速查") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("搜索（支持中英文）") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                    items(results, key = { it.key }) { field ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onShowHelp(field) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${field.label}  ${field.key}",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    field.help,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = grey,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (field.key in existingKeys) {
                                Text(
                                    "已有",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = grey,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            } else {
                                TextButton(onClick = { onInsert(field) }) { Text("插入") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
