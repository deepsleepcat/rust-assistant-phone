# 铁锈工坊 · 手机版（rust-assistant-phone）

Rusted Warfare 模组随身编辑器。工程内包名沿用 `ohmytxphone`
（`applicationId` 为 `com.rustassistant.phone`，代码包名保持上游的
`com.coldmint.rust.pro`）。

技术栈：**Android 原生（Kotlin）**，以
[Cold-Mint/RustAssistant](https://github.com/Cold-Mint/RustAssistant)
（铁锈助手，GPL-3.0）为底座换壳，替换其词典与模板数据为我们的数据资产，
并把原 Tauri 手机版的功能逐步移植为 Kotlin。

> 2026-11-28 架构换底：放弃 Tauri（Rust + 系统 WebView + React）方案，
> 以铁锈助手的成熟原生架构为主，旧 Tauri 代码在 git 历史。

## 已有功能（底座自带，开箱即用）

- **代码编辑器**：sora-editor 内核，中英文代码联想/自动补全（词典随包内置）
- **项目管理**：新建模组、导入 `.rwmod`/文件夹、打包导出、回收站
- **文件管理**：书签、搜索、多目录
- **模板系统**：17 个官方单位模板（我们的数据资产）+ 模板市场（社区）
- **mod-info 编辑、全局操作、优化器、打包**
- **炮塔连接设计画布**、单位书签、代码表/值类型表浏览
- **游戏同步**：把模组推到游戏目录
- **社区/账号/云模板/云翻译**（代码保留；原作者服务器已关停，
  服务器地址可在设置里改，服务端开源在
  [Cold-Mint/Backstage](https://github.com/Cold-Mint/Backstage)）

## 自手机工程移植的功能（本仓库新增）

- **语义检查器**（编辑器菜单「语义检查」）：16 条铁锈语义规则 +
  项目 `rules/*.json` 声明式自定义规则；结果列表点击跳转到行
  （`assistantCoreLibrary` 的 `semanticChecks` 包，纯逻辑可复用）
- **单位表单**（编辑器菜单「单位表单」）：常用字段可视化编辑，
  ini↔表单双向同步（保留注释/缩进/分隔符，只写改动字段）
- **模组关系图**（模组菜单「模组关系图」）：单位→图片/音效/弹体/炮塔
  引用扫描，悬空引用红色、跨模组引用橙色（`relationGraph` 包）
- **显示层精确回译**：编辑器打开时英文→中文翻译显示（底座自带），
  保存时行级精确回译——未改动行逐字节保留磁盘原文，只有改动行走
  词典回译（杜绝全文往返翻译破坏原文）
- **外部修改检测**：保存前比对磁盘基线（mtime+size），文件被其它应用
  修改时弹「重新载入 / 仍然覆盖」；冲突检测覆盖全部保存入口
- **中文对照面板**（编辑器菜单「中文对照」）：节/键英文原文→中文译名
  对照列表，点击跳行（只读，不落盘）
- **数据资产**：`data-assets/` 为权威数据源（词典/代码表/17 模板/AI 领域知识），
  经 `scripts/pack_dataset.py`、`scripts/pack_templates.py` 打包进应用 assets

待移植：AI 对话闭环（BYOK DeepSeek + 工具审批 + 写后质检）。

## 开发

```bash
# 需要本机环境（老项目验证过）：JDK 17、Android SDK 33/36、NDK 可选
./gradlew assembleDebug          # 出 debug APK（app/build/outputs/apk/debug/）
./gradlew :assistantCoreLibrary:compileDebugKotlin   # 只编核心库
python scripts/pack_dataset.py   # 重新打包词典数据集（改 data-assets 后）
python scripts/pack_templates.py # 重新打包模板包（改 data-assets/templates 后）
```

- 路径含中文时 `gradle.properties` 已保留 `android.overridePathCheck=true`。
- 上游仓库曾因 `.gitignore` 的 `*.jar` 规则丢失 `gradle-wrapper.jar` 导致
  克隆无法构建，本仓库已修正（wrapper jar 入库）。
- 原上游的 Firebase（崩溃上报/性能监控）已全部移除，`EventRecord`
  保留 API 改为空操作。
- 调试包由 Android Gradle 插件使用本地调试密钥签名；正式包需自行签名，
  仓库不包含签名密钥。
- 模拟器首次安装需授予「所有文件访问」权限（设置 → 应用 → 权限 → 文件）。

## 目录结构

```
app/                       主应用（原上游 com.coldmint.rust.pro 代码）
assistantCoreLibrary/      核心库（ini 解析/词典库/模板/炮塔/压缩）
  └─ semanticChecks/       语义检查器（移植）
  └─ unitForm/             单位表单逻辑（移植）
  └─ relationGraph/        模组关系图（移植）
editor/                    sora-editor fork（上游内置）
dialog/ imageactivity/ library/   上游通用组件
data-assets/               数据资产权威源（词典/代码表/17 模板/AI 领域知识）
scripts/                   数据打包脚本（词典 .rdb / 模板 .rp）
```

## 许可证

GPL-3.0（与上游铁锈助手及桌面版一致；数据资产随项目同许可分发）。
