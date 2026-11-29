# 铁锈工坊 · 手机版

铁锈工坊是一款 Android 原生的《铁锈战争》（Rusted Warfare）模组编辑器。可以在手机上创建、导入和打包模组，用中英文字典、单位表单和语义检查来编辑 `.ini` 文件。本地编辑、词典和内置模板不需要登录。

## 下载与安装

1. 打开 [GitHub Actions 构建列表](https://github.com/deepsleepcat/rust-assistant-phone/actions/workflows/check.yml?query=branch%3Amain+is%3Asuccess)，选择最近一次成功的构建。
2. 登录 GitHub，在构建页面底部的 **Artifacts** 中下载 `app-debug`，解压后打开 `app-debug.apk` 安装。这是调试版，不是正式发布包。
3. 应用最低系统要求为 **Android 6.0（API 23）**。导入或编辑模组时，按应用提示授权访问存储：Android 11 及以上需要「所有文件访问权限」，较早版本需要存储读写权限。

如果手机提示无法覆盖安装，可能是新旧 APK 的签名不同。先导出或备份模组和重要数据，再卸载旧版、安装新版。

## 快速上手

1. 在模组页打开创建向导，选择「创建模组」或「导入模组」。已有的 `.rwmod` 或模组文件夹可以导入。
2. 打开模组中的单位 `.ini` 文件。在编辑器菜单中用「单位表单」修改常用属性，用「语义检查」查找错误并跳转到对应行，也可以用「中文对照」查阅节名和键名。
3. 保存后可从模组菜单打开「模组关系图」，检查资源引用，再将模组打包导出或同步到游戏目录。

## 功能与当前限制

- **编辑与管理**：基于 sora-editor，支持中英文联想补全、文件搜索、书签、回收站、`mod-info.txt` 编辑和炮塔连接设计。
- **本地模板**：内置 17 个单位模板，可用于创建单位，不依赖模板市场。
- **语义检查**：编辑器可运行 16 条内置规则。核心库已支持声明式 JSON 自定义规则，但应用目前不会自动加载模组里的 `rules/*.json`。
- **单位表单**：可视化编辑核心、图形、攻击、移动和炮塔字段；只写回改动的字段。
- **模组关系图**：查看图片、音效、单位、弹体和炮塔等引用，区分缺失引用和跨模组引用。
- **中文显示与保存**：中文译名用于编辑器显示，保存时会回译为代码。能可靠对齐时，未修改的行复用磁盘原文；增删行导致无法对齐时，会回退到全文回译。
- **外部修改检测**：保存前比对文件的修改时间和大小。发现冲突时，可以选择「重新载入」（丢弃未保存改动）或「仍然覆盖」（用编辑器内容覆盖磁盘文件）。
- **联网功能**：保留社区、账号、云模板和云翻译代码。上游默认服务已关停，不影响本地编辑；服务端源码见 [Cold-Mint/Backstage](https://github.com/Cold-Mint/Backstage)。AI 对话功能尚未接入。

## 从源码构建

默认使用 [GitHub Actions](.github/workflows/check.yml) 构建调试版。需要在本机开发时，准备 **JDK 17**、Android SDK Platform **32 和 33**、Build Tools **30.0.3**，然后在项目根目录运行：

```bash
./gradlew :app:assembleDebug
```

Windows 的 PowerShell 可用 `.\gradlew.bat :app:assembleDebug`。Gradle Wrapper 随仓库提供；若提示找不到 Android SDK，可用 Android Studio 打开项目生成 `local.properties`，或设置 `ANDROID_HOME`。APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。调试包使用构建环境的调试密钥，正式包需自行签名，仓库不包含签名密钥。

### 目录结构

| 目录 | 用途 |
| --- | --- |
| `app/` | Android 应用和界面 |
| `assistantCoreLibrary/` | INI 处理、词典、语义检查、单位表单和模组关系图 |
| `editor/` | sora-editor 编辑器模块 |
| `dialog/`、`imageactivity/`、`library/` | 通用组件 |
| `data-assets/` | 词典、代码表和模板等源数据 |
| `scripts/` | 数据资产打包脚本 |

### 更新内置数据

正常构建直接使用仓库已包含的数据包，不需要运行 Python。修改 `data-assets/` 后，可用 Python 3 重新打包：

- `python scripts/pack_dataset.py`：更新 `app/src/main/assets/dataBase_phone_v1.0.rdb` 等词典资源。
- `python scripts/pack_templates.py`：更新 `app/src/main/assets/baseTemplate_phone_v1.0.rp`。脚本需要从[上游模板包](https://github.com/deepsleepcat/rust-assistant-phone/blob/d080f12935fa7528a9f4dcceb151087d43771bdd/app/src/main/assets/baseTemplate_v2.0.rp)提取图标。运行前将该文件临时放到 `app/src/main/assets/baseTemplate_v2.0.rp`，打包后移除临时文件，只保留更新后的内置模板包。

## 项目来源与许可证

本项目以 [Cold-Mint/RustAssistant](https://github.com/Cold-Mint/RustAssistant) 为底座，保留上游 Kotlin 原生架构和代码包名 `com.coldmint.rust.pro`，应用 ID 为 `com.rustassistant.phone`。旧 Tauri 手机版代码保留在 Git 历史中。许可证见 [GPL-3.0](LICENSE)。
