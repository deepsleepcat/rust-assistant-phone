#!/usr/bin/env python
"""把 data-assets/ 里的五张词典表打包成 RustAssistant 数据集（.rdb）。

数据集 = zip 包：DataBaseManifest.json + code/section/value_type/
chain_inspection/game_version 五张 JSON 表（顶层 {name, data:[...]}），
首次启动时 StartViewModel 解压后由 CodeDataBase.loadDataSet(Copy) 灌入 Room。

用法：
    python scripts/pack_dataset.py            # 生成到 app/src/main/assets/

其余资产（dialect/logicboolean/translations/units/vocabulary/templates）
不是词典表，会作为独立 JSON 复制进 assets，供后续移植功能使用。
"""
import json
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
DATA = REPO / "data-assets"
ASSETS = REPO / "app" / "src" / "main" / "assets"

TABLES = {
    "chain_inspection": "chain_inspection.json",
    "code": "code.json",
    "game_version": "game_version.json",
    "section": "section.json",
    "value_type": "value_type.json",
}

# 随包携带、但不在词典表清单里的附加数据（双语显示/语义检查/AI 用）
EXTRA = [
    "dialect.json",
    "logicboolean.json",
    "translations.json",
    "units.json",
    "vocabulary.json",
]

MANIFEST = {
    "author": "ohmytxphone",
    "describe": "铁锈工坊内置词典数据集（源自 rust-assistant-desktop 数据资产）",
    "id": "ohmytx_dataset",
    "name": "铁锈工坊内置词典",
    "tables": {k: v for k, v in TABLES.items()},
    "updateLog": ["2026-11-28 基于手机工程 data-assets 重建数据集"],
    "versionName": "1.0.0",
    "versionNumber": 1,
    "minAppVersion": 1,
}


def main() -> None:
    ASSETS.mkdir(parents=True, exist_ok=True)
    target = ASSETS / "dataBase_phone_v1.0.rdb"
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("DataBaseManifest.json",
                    json.dumps(MANIFEST, ensure_ascii=False, indent=2))
        for key, filename in TABLES.items():
            zf.writestr(filename, (DATA / filename).read_text(encoding="utf-8"))
    print(f"已生成 {target.relative_to(REPO)} "
          f"({target.stat().st_size // 1024} KB, 含 {len(TABLES)} 张表)")

    for name in EXTRA:
        src = DATA / name
        dst = ASSETS / name
        dst.write_bytes(src.read_bytes())
        print(f"已复制 {name} -> assets/")


if __name__ == "__main__":
    main()
