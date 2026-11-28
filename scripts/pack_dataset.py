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

# manifest.tables 的值必须带前导 "/"（上游 DataSet.getAbsolutePath 是直接拼接
# folder + path，不带分隔符；上游 rdb 清单即 "/tables/code.json" 形式）
TABLE_FILES = {
    "tables/" + filename: filename for filename in TABLES.values()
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
    "updateLog": [
        "1.0.2 规范化表字段（缺失字段补 Room 实体默认值，修复 NOT NULL 约束灌库失败）",
        "1.0.1 修复 manifest 表路径（须带 / 前缀，上游 DataSet 直接拼接）",
        "1.0.0 基于手机工程 data-assets 重建数据集",
    ],
    "versionName": "1.0.2",
    "versionNumber": 3,
    "minAppVersion": 1,
}

# 各表字段的缺省值（对齐 assistantCoreLibrary Room 实体默认值；
# JSON 缺字段时 Gson 会塞 null，Room 的 NOT NULL 约束会拒绝整批插入）
TABLE_DEFAULTS = {
    "code.json": {
        "translate": "", "description": "", "type": "", "section": "",
        "demo": " ", "addVersion": 1, "removeVersion": -1,
    },
    "value_type.json": {
        "rule": "", "external": "", "offset": "", "list": "",
        "tag": "", "describe": "",
    },
    "section.json": {
        "needName": False, "isVisible": True, "isAvailable": True,
    },
    "chain_inspection.json": {"list": ""},
    "game_version.json": {},
}


def normalize_table(filename: str, raw: str) -> str:
    """补全缺失字段（默认值见 TABLE_DEFAULTS），返回规范化后的 JSON 文本。"""
    defaults = TABLE_DEFAULTS.get(filename)
    if not defaults:
        return raw
    data = json.loads(raw)
    changed = 0
    for row in data.get("data", []):
        for key, value in defaults.items():
            if row.get(key) is None:
                row[key] = value
                changed += 1
    if changed:
        print(f"  {filename}: 补全 {changed} 处缺失字段")
    return json.dumps(data, ensure_ascii=False)


def main() -> None:
    ASSETS.mkdir(parents=True, exist_ok=True)
    target = ASSETS / "dataBase_phone_v1.0.rdb"
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as zf:
        manifest = dict(MANIFEST)
        # tables 值带前导 "/"（与上游格式一致，路径拼接直接连字符串）
        manifest["tables"] = {key: "/tables/" + filename for key, filename in TABLES.items()}
        zf.writestr("DataBaseManifest.json",
                    json.dumps(manifest, ensure_ascii=False, indent=2))
        for zip_name, filename in TABLE_FILES.items():
            zf.writestr(zip_name, normalize_table(filename, (DATA / filename).read_text(encoding="utf-8")))
    print(f"已生成 {target.relative_to(REPO)} "
          f"({target.stat().st_size // 1024} KB, 含 {len(TABLES)} 张表)")

    for name in EXTRA:
        src = DATA / name
        dst = ASSETS / name
        dst.write_bytes(src.read_bytes())
        print(f"已复制 {name} -> assets/")


if __name__ == "__main__":
    main()
