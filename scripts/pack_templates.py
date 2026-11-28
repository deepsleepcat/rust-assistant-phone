#!/usr/bin/env python
"""把 data-assets/templates/ 的 17 个模板打包成 RustAssistant 模板包（.rp）。

模板包 = zip：若干模板 JSON（格式与上游 RustAssistant 完全一致，直接可用）
+ 两个通用图标（icon.png、template/tank-template-icon.png，从原上游包提取）。
首次启动时 StartViewModel.importingTemplatePackage 解压到用户模板目录。

用法：
    python scripts/pack_templates.py
"""
import json
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
TEMPLATES = REPO / "data-assets" / "templates"
ASSETS = REPO / "app" / "src" / "main" / "assets"
NEW_RP = ASSETS / "baseTemplate_phone_v1.0.rp"
# 图标来源：仓库内的旧上游包；没有时回退到本机的上游克隆
UPSTREAM_RP_CANDIDATES = [
    ASSETS / "baseTemplate_v2.0.rp",
    Path(r"D:\xiangmu\mao\tx\ohmytx项目\RustAssistant\app\src\main\assets\baseTemplate_v2.0.rp"),
]

# 从上游包原样带过来的通用图标
ICON_FILES = ["icon.png", "template/tank-template-icon.png"]

# 包描述文件（LocalTemplatePackage.INFONAME），缺了它模板列表不认这个包
TEMPLATE_INFO = {
    "name": "铁锈工坊内置模板包V1.0",
    "name_en": "OhMyTx Base Template Package V1.0",
    "name_ja": "テンプレートパッケージV1.0",
    "name_zh_TW": "鐵鏽工坊內置模板包V1.0",
    "description": "铁锈工坊手机版内置模板包（源自 rust-assistant-desktop 数据资产，与上游格式一致）。\n包含 17 个官方单位模板：基础轰炸机/工程兵/坦克/重型战舰/潜艇/工厂/瞭望塔/机枪塔、中级反核发射井/水晶/实验蜘蛛/实验坦克/核弹发射井、通用机枪坦克、资源池与空白模板。",
    "developer": "ohmytxphone",
    "update": "1.0 基于桌面版数据资产重建，与上游 RustAssistant 模板格式完全一致",
    "versionName": "1.0",
    "versionNum": 1,
    "appVersionNum": 1,
}


def main() -> None:
    json_files = sorted(TEMPLATES.glob("*.json"))
    if not json_files:
        raise SystemExit("data-assets/templates 下没有 .json 模板")
    with zipfile.ZipFile(NEW_RP, "w", zipfile.ZIP_DEFLATED) as out:
        out.writestr("template_info.txt",
                     json.dumps(TEMPLATE_INFO, ensure_ascii=False, indent=2))
        for f in json_files:
            # 校验 JSON 合法且字段齐全（防呆：不合法直接失败）
            with f.open(encoding="utf-8") as fh:
                data = json.load(fh)
            for key in ("name", "data", "language", "action"):
                if key not in data:
                    raise SystemExit(f"{f.name} 缺少字段 {key}")
            out.writestr(f.name, json.dumps(data, ensure_ascii=False))
        upstream = next((p for p in UPSTREAM_RP_CANDIDATES if p.exists()), None)
        if upstream is None:
            raise SystemExit("找不到上游模板包（提取通用图标用）")
        with zipfile.ZipFile(upstream) as old:
            for name in ICON_FILES:
                out.writestr(name, old.read(name))
    print(f"已生成 {NEW_RP.relative_to(REPO)} "
          f"({NEW_RP.stat().st_size // 1024} KB, {len(json_files)} 个模板)")


if __name__ == "__main__":
    main()
