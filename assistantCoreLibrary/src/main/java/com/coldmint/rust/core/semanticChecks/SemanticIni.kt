package com.coldmint.rust.core.semanticChecks

/**
 * 语义检查器共享解析工具（移植自 semanticChecks/helpers.ts）：
 * - 单趟构建「行 → 节」索引，全部检查器共用（避免每个检查器重复扫描全文）：
 *   runSemanticChecks 解析一次，经 ctx.parsed 注入，检查器用 getIni() 取；
 * - 每节直接携带键值行列表（keyValuesInSection 变 O(1)，避免节数 × 行数的
 *   全量 filter）；
 * - 键值解析（剥离行内注释、中文显示层回译）；
 * - 数字解析与正数判定。
 *
 * 行号约定：对外一律 1 基（与 AI 质检清单一致）；内部索引 0 基。
 */

/** 已解析的节：name 为节名（原始大小写），startLine/endLine 为 1 基行号（endLine 不含）；
 * kvs 为节内键值行（单趟构建，O(1) 取用） */
class ParsedSection(
    val name: String,
    /** 节名（小写，匹配用） */
    val lower: String,
    val startLine: Int,
    var endLine: Int,
    /** 本节内的键值行（按行号升序） */
    val kvs: MutableList<ParsedKeyValue> = mutableListOf()
)

/** 键值行：key 为原文键名，value 为剥离行内注释后的值（含中文原样） */
data class ParsedKeyValue(
    val key: String,
    val value: String,
    /** 1 基行号 */
    val line: Int
)

/** 单趟解析结果（runSemanticChecks 注入 ctx.parsed 供全部检查器共享） */
class ParsedIni(
    val lines: List<String>,
    val sections: List<ParsedSection>,
    /** 全部键值行（节内 + 节外，按行号升序） */
    val keyValues: List<ParsedKeyValue>
)

private val SECTION_RE = Regex("""^\s*\[(.+?)\]\s*(?:#.*)?$""")

/** 键值行解析：key: value 或 key = value（引擎两种写法都认；取先出现的分隔符）。
 * 值后允许行内注释；# 颜色值不剥离。键不允许含 :（否则 ROOT:units/x.png 这类
 * 值里的冒号会把键截断）。 */
private val KV_RE = Regex("""^([^:#][^:]*?)\s*(?::|=)\s*(.*)$""")

/** 剥离行内注释 */
fun stripInlineComment(value: String): String =
    value.replace(Regex("""[ \t]+#.*$"""), "").trim()

/** 单趟解析全文：行数组（保留原文）、节索引（含节内键值行）、全部键值行 */
fun parseIni(content: String): ParsedIni {
    val lines = content.split(Regex("""\r?\n"""))
    val sections = mutableListOf<ParsedSection>()
    val keyValues = mutableListOf<ParsedKeyValue>()
    var current: ParsedSection? = null
    // 引擎多行字符串（""" 语法）：串内行是值的一部分，不参与节/键值解析
    //（否则描述文本里的「key: value」会被语义检查器误报）
    var inString = false
    for (i in lines.indices) {
        val text = lines[i]
        val trimmed = text.trim()
        if (inString) {
            // 串内：任何行（含 # 注释行——引擎串内照样扫描闭合符）出现 """ 即闭合
            if (trimmed.contains("\"\"\"")) inString = false
            continue
        }
        // 非注释行出现 """ 即进入多行字符串（引擎：注释行整行跳过，不触发）。
        // 同一行开闭（key: """text"""）不算进入多行串——第二个 """ 即闭合符
        if (!trimmed.startsWith("#") && trimmed.contains("\"\"\"")) {
            val first = trimmed.indexOf("\"\"\"")
            if (trimmed.indexOf("\"\"\"", first + 3) == -1) inString = true
            continue
        }
        val sec = SECTION_RE.find(text)
        if (sec != null) {
            current?.endLine = i + 1 // 前一节结束（不含本行）
            val name = sec.groupValues[1].trim()
            val next = ParsedSection(
                name = name,
                lower = name.lowercase(),
                startLine = i + 1,
                endLine = lines.size + 1
            )
            sections.add(next)
            current = next
            continue
        }
        val kv = KV_RE.find(text)
        if (kv != null) {
            val entry = ParsedKeyValue(
                key = kv.groupValues[1].trim(),
                value = stripInlineComment(kv.groupValues[2]),
                line = i + 1
            )
            keyValues.add(entry)
            current?.kvs?.add(entry)
        }
        if (current != null) current.endLine = i + 2 // 已确认仍在本节内
    }
    return ParsedIni(lines, sections, keyValues)
}

/** 取共享解析结果（检查器统一入口）：框架已注入 ctx.parsed 时直接用，否则兜底自解析 */
fun getIni(ctx: SemanticCheckContext?, content: String): ParsedIni =
    ctx?.parsed ?: parseIni(content)

/** 取某节内的键值行（O(1)：节解析时已归集） */
fun keyValuesInSection(section: ParsedSection): List<ParsedKeyValue> = section.kvs

/** 键名回译（中文显示层 x坐标 → x）：整串回译 + _ 分段回译 */
fun toEnKey(key: String, zhToEn: ((String) -> String?)?): String {
    if (zhToEn == null) return key
    val direct = zhToEn(key)
    if (direct != null) return direct
    if (key.contains('_')) {
        return key.split('_').joinToString("_") { seg -> zhToEn(seg) ?: seg }
    }
    return key
}

/** 节名单词回译（[炮塔_1] 的段「炮塔」→ turret）：优先节名表（section.json 译名，
 * 无条件收录），回落注入词典。节名位置必须得到节名——键译名可能被节名覆盖
 *（「价格」曾被虚构节 prices 覆盖成 prices）也可能撞车（炮塔→节 turret vs 键
 * c_turret_t1），不能与 toEnKey 的键位置共用同一词典。 */
fun sectionWordEn(word: String, ctx: SemanticCheckContext?): String {
    val fromTable = ctx?.sectionZhToEn?.get(word)
    if (fromTable != null) return fromTable
    return ctx?.zhToEn?.invoke(word) ?: word
}

/** 节名回译（[炮塔_1] → turret_1） */
fun sectionEnName(section: ParsedSection, ctx: SemanticCheckContext?): String {
    val translated = section.name.split('_').joinToString("_") { seg -> sectionWordEn(seg, ctx) }
    return translated.lowercase()
}

/** 数字解析：支持正负小数/整数、科学计数；非数字返回 null */
fun toNumber(value: String): Double? {
    val v = value.trim()
    if (v.isEmpty()) return null
    return v.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/**
 * 时间解析：支持引擎时间后缀「s」（如 0.2s、30s → 秒数）；纯数字原样返回；
 * 非法返回 null。注意不能直接改 toNumber——maxHp 等纯数值字段引擎用
 * Float.parseFloat，带 s 后缀会抛错，必须保持不认。
 */
fun toTimeNumber(value: String): Double? {
    val v = value.trim()
    if (v.isEmpty()) return null
    val m = Regex("""^(-?\d+(?:\.\d+)?)s?$""").find(v) ?: return null
    return m.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() }
}

/**
 * 解析「单位列表」类值（spawnUnits/convertTo 等），按引擎 ci.java 语法：
 * 值 = 段(,段...)，每段 = 「单位名[*数量][(参数=值,...)]」。
 * 括号参数段内的逗号不是分段符（先剥括号段再按逗号分）；
 * 数量 *N 在括号段之后剥。返回单位名列表（保留 CUSTOM: 前缀与原始大小写——
 * CUSTOM: 是跨模组引用标记，由调用方判定跳过存在性检查）。
 */
fun parseUnitListValue(value: String): List<String> {
    val out = mutableListOf<String>()
    // 括号感知分段：括号深度 > 0 时的逗号属于参数段，不算分隔
    val segs = mutableListOf<String>()
    var depth = 0
    var cur = StringBuilder()
    for (ch in value) {
        when {
            ch == '(' -> depth++
            ch == ')' -> depth = maxOf(0, depth - 1)
        }
        if (ch == ',' && depth == 0) {
            segs.add(cur.toString())
            cur = StringBuilder()
            continue
        }
        cur.append(ch)
    }
    segs.add(cur.toString())
    for (raw in segs) {
        var seg = raw.trim()
        if (seg.isEmpty()) continue
        // 括号参数段（以 ) 结尾的 (...) 段）
        val open = seg.indexOf('(')
        if (open > 0 && seg.endsWith(")")) seg = seg.slice(0 until open)
        // 数量后缀 *N（按 * 分割，[0] 是单位名）
        if (Regex("""\*\d+$""").containsMatchIn(seg)) {
            seg = seg.slice(0 until seg.lastIndexOf('*'))
        }
        if (seg.isBlank()) continue
        out.add(seg.trim())
    }
    return out
}

/** 枚举合法性：忽略大小写后必须命中白名单 */
fun isEnumValue(value: String, allowed: Set<String>): Boolean =
    allowed.contains(value.trim().lowercase())

/**
 * 游戏内置单位名（官方单位 builtFrom/convertTo 引用但不在 assets/units 下，
 * 从官方数据提取一次硬编码）：检查引用完整性时视为存在，避免误报。
 * 统一小写存储，匹配时大小写不敏感。
 */
val BUILTIN_UNITS: Set<String> = setOf(
    "airfactory",
    "seafactory",
    "landfactory",
    "experimentallandfactory",
    "builder",
    "commandcenter",
    "bugnestn",
    "modularspider_nano",
    "robotcrab",
    "tank"
)

/** 构建大小写不敏感的单位名集合（ctx.unitNames 原始大小写 → 小写集合） */
fun lowerUnitNames(unitNames: Set<String>?): Set<String> =
    unitNames?.map { it.lowercase() }?.toSet() ?: emptySet()
