package cn.deepsleepcat.workshop

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** 底部导航的三个入口：项目、资料、我的。每个入口都对应实际功能。 */
private enum class MainTab(val label: String, val icon: ImageVector) {
    PROJECTS("项目", Icons.Filled.Home),
    FIELDS("资料", Icons.Filled.Info),
    ME("我的", Icons.Filled.Person),
}

/**
 * 应用根界面。编辑时由 [BilingualEditor] 接管整个内容区（它自带顶部栏与编辑操作），
 * 外层负责系统返回拦截、未保存确认、Snackbar 反馈与 SAF 导出。
 * 内容区通过 consumeWindowInsets(padding) 消费 Scaffold 的 insets，避免编辑器再次添加内边距。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkshopApp(viewModel: WorkshopViewModel) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val editor by viewModel.editor.collectAsStateWithLifecycle()
    val browser by viewModel.browser.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var tabName by rememberSaveable { mutableStateOf(MainTab.PROJECTS.name) }
    val tab = MainTab.valueOf(tabName)
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> if (uri != null) viewModel.exportTo(uri) }

    // SAF 导入：用户选择的任意文件复制进当前目录。
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importFromUri(uri) }

    val current = editor
    val opened = browser
    val openedTitle = projects.firstOrNull { it.id == opened?.projectId }?.name ?: "项目"

    // 返回顺序：编辑器（未保存先确认）→ 目录逐级返回 → 根目录关闭项目。
    BackHandler(enabled = current != null || opened != null) {
        when {
            current != null -> if (current.dirty) showDiscard = true else viewModel.closeEditor()
            else -> viewModel.browserBack()
        }
    }

    Scaffold(
        topBar = {
            if (current == null && opened == null) {
                if (tab == MainTab.PROJECTS) {
                    TopAppBar(
                        title = { Text("铁锈工坊") },
                        actions = {
                            IconButton(onClick = {
                                if (searchOpen) {
                                    searchOpen = false
                                    searchQuery = ""
                                } else {
                                    searchOpen = true
                                }
                            }) {
                                Icon(Icons.Filled.Search, contentDescription = "搜索项目")
                            }
                        },
                    )
                } else {
                    TopAppBar(title = { Text(tab.label) })
                }
            }
        },
        bottomBar = {
            if (current == null && opened == null) {
                NavigationBar {
                    MainTab.values().forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tabName = item.name },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (current == null && opened == null && tab == MainTab.PROJECTS) {
                FloatingActionButton(
                    onClick = { showCreate = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "新建项目")
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().consumeWindowInsets(padding).padding(padding)) {
            when {
                current != null -> BilingualEditor(
                    editor = current,
                    onTextChange = viewModel::updateText,
                    onBack = {
                        if (current.dirty) showDiscard = true else viewModel.closeEditor()
                    },
                    onSave = viewModel::save,
                    onExport = {
                        // mod-info.txt 用模组名作为文件名；单位配置等其他文件用项目名。
                        val base = if (current.path == ModStore.MOD_INFO_NAME) current.title else openedTitle
                        val name = base.take(48).replace('/', '_').replace('\\', '_')
                        exportLauncher.launch("$name.rwmod")
                    },
                )
                opened != null -> ProjectBrowser(
                    state = opened,
                    projectTitle = openedTitle,
                    onOpen = viewModel::openEntry,
                    onBack = { viewModel.browserBack() },
                    onCreateFolder = viewModel::createFolder,
                    onCreateFile = viewModel::createFile,
                    onImport = { importLauncher.launch(arrayOf("*/*")) },
                    onRename = viewModel::rename,
                    onMove = viewModel::moveTo,
                    onCopy = viewModel::copyTo,
                    onDelete = viewModel::delete,
                    onExport = { exportLauncher.launch("${openedTitle.take(48).replace('/', '_').replace('\\', '_')}.rwmod") },
                )
                tab == MainTab.PROJECTS -> ProjectListScreen(
                    projects = projects,
                    searchOpen = searchOpen,
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onCloseSearch = {
                        searchOpen = false
                        searchQuery = ""
                    },
                    onOpen = { viewModel.openProject(it) },
                )
                tab == MainTab.FIELDS -> FieldsScreen()
                else -> MeScreen(projectCount = projects.size)
            }
        }
    }

    if (showCreate) {
        CreateProjectDialog(
            onDismiss = { showCreate = false },
            onConfirm = { name ->
                showCreate = false
                viewModel.createProject(name)
            },
        )
    }

    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("有未保存的修改") },
            text = { Text("返回前是否保存这些修改？") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscard = false
                    scope.launch {
                        if (viewModel.saveCurrent()) viewModel.closeEditor()
                    }
                }) { Text("保存并返回") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showDiscard = false
                        viewModel.closeEditor()
                    }) { Text("放弃修改") }
                    TextButton(onClick = { showDiscard = false }) { Text("取消") }
                }
            },
        )
    }
}

/** 项目列表：点击右上角搜索图标后才显示搜索框；列表无卡片背景，整行可点。 */
@Composable
private fun ProjectListScreen(
    projects: List<ModInfo>,
    searchOpen: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onOpen: (String) -> Unit,
) {
    if (projects.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("还没有模组项目", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "点击右下角 + 新建一个项目。",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val keyword = query.trim()
    val visible = if (keyword.isEmpty()) projects else projects.filter {
        it.name.contains(keyword, ignoreCase = true)
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        if (searchOpen) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                singleLine = true,
                placeholder = { Text("按名称搜索") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = onCloseSearch) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭搜索")
                    }
                },
            )
        }
        Text(
            "最近项目",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        if (visible.isEmpty()) {
            Text(
                "没有匹配的项目",
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                items(visible, key = { it.id }) { project ->
                    ProjectRow(project = project, onClick = { onOpen(project.id) })
                }
            }
        }
    }
}

/** 单行项目：左侧小圆角灰方块图标，右侧名称与「模组 · 修改时间」两行。 */
@Composable
private fun ProjectRow(project: ModInfo, onClick: () -> Unit) {
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Create,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                project.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "模组 · ${formatter.format(Date(project.modified))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 资料页：搜索 mod 字段说明，数据来自 [ModFields.search]。 */
@Composable
private fun FieldsScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    // 模组字段与单位字段合并展示，去掉重复键。
    val results = remember(query) {
        (ModFields.search(query) + UnitFields.search(query)).distinctBy { it.key }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine = true,
            placeholder = { Text("搜索字段名或说明") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        )
        if (results.isEmpty()) {
            Text(
                "没有匹配的字段",
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(results, key = { it.key }) { field ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(field.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                field.key,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(field.help, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "示例：${field.example}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 我的：存储说明、版本号与项目数量。内容可滚动。 */
@Composable
private fun MeScreen(projectCount: Int) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InfoCard(title = "项目数", body = "$projectCount 个")
        InfoCard(title = "版本", body = BuildConfig.VERSION_NAME)
        InfoCard(
            title = "存储说明",
            body = "项目保存在应用内部目录，仅存于本机。卸载应用会删除全部项目，请先通过「导出」保存 .rwmod 文件。",
        )
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CreateProjectDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val error = if (name.isBlank()) null else runCatching { ModStore.validateName(name) }.exceptionOrNull()?.message
    val canCreate = name.isNotBlank() && error == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建项目") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("模组名称") },
                singleLine = true,
                isError = error != null,
                supportingText = { Text(error ?: "最多 ${ModStore.MAX_NAME_LENGTH} 个字符") },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(ModStore.validateName(name)) },
                enabled = canCreate,
            ) { Text("创建") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
