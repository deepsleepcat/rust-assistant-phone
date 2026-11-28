package com.coldmint.rust.core.unitForm

/**
 * 单位表单 ↔ 代码双向同步（移植自手机工程 unitFormSync.ts）：
 * - parseUnitForm：解析文件各节键值 → 表单状态（含行号定位；重复键记录全部出现，
 *   表单显示游戏实际生效值 = 最后一处）；支持冒号与等号两种分隔符（引擎两者都接受）；
 * - applyUnitFormValue：表单单字段变更 → 更新文件内容（保留缩进/原分隔符/行尾，
 *   更新生效行 = 最后一次出现）；值中的 # 属于值本身（引擎只把整行 # 当注释）；
 * - 三引号（\"\"\"）多行字符串块整体跳过（块内内容不是键值对）；
 * - 炮塔节按完整节名（turret_1/turret_2/…）独立成组，避免多炮塔互相串值；
 * - 兼容中文显示层（zhToEn/enToZh 词典）与 CRLF/LF 行尾。
 */

/** 表单单字段值 */
data class UnitFormValue(
    val key: String,
    /** 生效值（重复键 = 最后一处；不剥离 # ——引擎视之为值的一部分） */
    var value: String,
    /** 该键是否已存在于文件中 */
    val present: Boolean,
    /** 生效行号（1 基；重复键 = 最后一处） */
    var line: Int? = null,
    /** 重复出现的全部行号（仅重复 ≥2 处时提供，含生效行） */
    var dupLines: List<Int>? = null
)

/** 表单状态：实际节名（小写，如 core / turret_1）→ 字段值 */
typealias UnitFormState = MutableMap<String, MutableList<UnitFormValue>>

typealias ZhToEn = (String) -> String?
typealias EnToZh = (String) -> String?

class ParseUnitFormOptions(val zhToEn: ZhToEn? = null)

class ApplyUnitFormOptions(
    val zhToEn: ZhToEn? = null,
    val enToZh: EnToZh? = null
)

private val SECTION_RE = Regex("""^\s*\[(.+?)\]\s*(?:#.*)?$""")
// 分隔符支持冒号与等号（引擎 ab.java 两种都接受）；捕获分隔符以保留原写法
private val KV_RE = Regex("""^([^:#=][^:=]*?)\s*([:=])\s*(.*)$""")

/** 统一斜杠（Windows 反斜杠 → posix 正斜杠） */
fun normSlashes(p: String): String = p.replace('\\', '/')

/** 键名回译（中文显示层 x坐标 → x） */
private fun toEnKey(key: String, zhToEn: ZhToEn?): String {
    if (zhToEn == null) return key
    val direct = zhToEn(key)
    if (direct != null) return direct
    if (key.contains('_')) {
        return key.split('_').joinToString("_") { seg -> zhToEn(seg) ?: seg }
    }
    return key
}

/** 值回译（中文显示层 是/真 → true） */
private fun toEnValue(value: String, zhToEn: ZhToEn?): String {
    if (zhToEn == null || value.isEmpty()) return value
    val en = zhToEn(value.trim())
    return if (en != null && en != value.trim()) en else value
}

/** 该行是否处于三引号块边界（""" 出现奇数次 = 状态翻转） */
private fun flipsTripleQuote(line: String): Boolean {
    var count = 0
    var idx = line.indexOf("\"\"\"")
    while (idx >= 0) {
        count++
        idx = line.indexOf("\"\"\"", idx + 3)
    }
    return count % 2 == 1
}

/** 逐行解析条目（节行或键值行） */
internal sealed class IniLineEntry {
    class Section(val index: Int, val name: String) : IniLineEntry()
    class Kv(
        val index: Int,
        val section: String,
        val key: String,
        val sep: Char,
        val rawValue: String,
        val rawKey: String,
        val indent: String
    ) : IniLineEntry()
}

/** 纯函数：逐行解析 INI（跳过整行注释与三引号块），供 parse/apply 共用。
 * 同时产出节行与键值行；zhToEn 只作用于节名/键名（值层由调用方处理）。 */
internal fun walkLines(lines: List<String>, zhToEn: ZhToEn?): List<IniLineEntry> {
    val out = mutableListOf<IniLineEntry>()
    var section = ""
    var inTriple = false
    for (i in lines.indices) {
        val line = lines[i]
        if (inTriple) {
            if (flipsTripleQuote(line)) inTriple = false
            continue
        }
        if (flipsTripleQuote(line)) {
            // 单行自闭合（偶数次不会进这里）或块开启行
            inTriple = true
            continue
        }
        val trimmed = line.trim()
        if (trimmed.startsWith("#") || trimmed.startsWith(";")) continue
        val sec = SECTION_RE.find(line)
        if (sec != null) {
            section = toEnKey(sec.groupValues[1].trim(), zhToEn).lowercase()
            out.add(IniLineEntry.Section(i, section))
            continue
        }
        val kv = KV_RE.find(line)
        if (kv == null || section.isEmpty()) continue
        val indentMatch = Regex("""^(\s*)""").find(line)
        out.add(
            IniLineEntry.Kv(
                index = i,
                section = section,
                key = toEnKey(kv.groupValues[1].trim(), zhToEn),
                sep = kv.groupValues[2][0],
                rawValue = kv.groupValues[3],
                rawKey = kv.groupValues[1].trim(),
                indent = indentMatch?.groupValues?.get(1) ?: ""
            )
        )
    }
    return out
}

/**
 * 解析单位文件 → 表单状态（只含 UNIT_FORM_GROUPS 里定义的字段）。
 * state 键 = 文件中的实际节名（core / graphics / turret_1 / turret_2 / …）：
 * 多炮塔各节独立，杜绝「表单合并所有炮塔、编辑串值」。重复键保留全部出现，
 * value 取最后一处（游戏实际生效值），dupLines 记录全部行号。
 */
fun parseUnitForm(content: String, options: ParseUnitFormOptions = ParseUnitFormOptions()): UnitFormState {
    val zhToEn = options.zhToEn
    val state: UnitFormState = linkedMapOf()
    val lines = content.split(Regex("""\r?\n"""))
    for (entry in walkLines(lines, zhToEn)) {
        when (entry) {
            is IniLineEntry.Section -> {
                // 已知组节登记（空节也保留，fillDefaults 补默认值）
                if (findUnitGroup(entry.name) != null) {
                    if (!state.containsKey(entry.name)) state[entry.name] = mutableListOf()
                }
            }
            is IniLineEntry.Kv -> {
                val group = findUnitGroup(entry.section) ?: continue
                val field = group.fields.firstOrNull { it.key.lowercase() == entry.key.lowercase() } ?: continue
                val list = state.getOrPut(entry.section) { mutableListOf() }
                val hit = list.firstOrNull { it.key.lowercase() == field.key.lowercase() }
                if (hit != null) {
                    // 重复键：游戏使用最后一处；表单显示生效值并保留全部行号供提示
                    val prev = hit.dupLines ?: hit.line?.let { listOf(it) } ?: emptyList()
                    hit.value = toEnValue(entry.rawValue.trim(), zhToEn)
                    hit.line = entry.index + 1
                    hit.dupLines = prev + (entry.index + 1)
                } else {
                    list.add(
                        UnitFormValue(
                            key = field.key,
                            value = toEnValue(entry.rawValue.trim(), zhToEn),
                            present = true,
                            line = entry.index + 1
                        )
                    )
                }
            }
        }
    }
    return state
}

private fun fillOneGroup(group: UnitFieldGroup, existing: List<UnitFormValue>): MutableList<UnitFormValue> {
    val list = mutableListOf<UnitFormValue>()
    for (f in group.fields) {
        val hit = existing.firstOrNull { it.key.lowercase() == f.key.lowercase() }
        list.add(hit ?: UnitFormValue(key = f.key, value = f.defaultValue ?: "", present = false))
    }
    return list
}

/** 缺失的字段补默认值（表单展示用；写回时不落盘——只有用户改动才写入）。
 * 炮塔组按文件中的实际节（turret_1/turret_2/…）逐节实例化；文件没有炮塔节时不生成。 */
fun fillDefaults(state: UnitFormState): UnitFormState {
    val out: UnitFormState = linkedMapOf()
    for (group in UNIT_FORM_GROUPS) {
        if (group.section == "turret") {
            for (secName in state.keys.filter { Regex("""^turret(_|$)""").containsMatchIn(it) }) {
                out[secName] = fillOneGroup(group, state[secName] ?: emptyList())
            }
            continue
        }
        out[group.section] = fillOneGroup(group, state[group.section] ?: emptyList())
    }
    return out
}

/** 全部组定义（表单按此顺序渲染） */
fun findFormGroups(): List<UnitFieldGroup> = UNIT_FORM_GROUPS

/** 判断文本是否单位文件（出现 [core]/[核心] 节；表单面板用） */
fun isUnitFile(content: String): Boolean =
    Regex(
        """^\s*\[(?:core|核心)\]\s*(?:#.*)?$""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
    ).containsMatchIn(content)

/**
 * 表单字段变更 → 新文件内容。
 * sectionName 为完整节名（'core' / 'turret_1'；节不存在则按该名创建）：
 * - 键已存在：更新生效行（最后一处，游戏实际读取的值），保留缩进与原分隔符；
 * - 键不存在且节存在：追加到节尾；
 * - 键不存在且节不存在：创建节并追加（追加到文件尾）。
 * 中文显示层：追加新键时用 enToZh 反查中文键名（与文件语言一致）。
 */
fun applyUnitFormValue(
    content: String,
    sectionName: String,
    key: String,
    value: String,
    options: ApplyUnitFormOptions = ApplyUnitFormOptions()
): String {
    val zhToEn = options.zhToEn
    val enToZh = options.enToZh
    val crlf = content.contains("\r\n")
    val lines = content.split(Regex("""\r?\n""")).toMutableList()
    val targetSection = sectionName.lowercase()

    // 找目标节与键的位置（键取最后一处 = 生效行；三引号块内不匹配）
    var sectionLine = -1
    var sectionEnd = lines.size
    var keyLine = -1
    var keySep = ':'
    var keyRawName = key
    for (entry in walkLines(lines, zhToEn)) {
        if (entry is IniLineEntry.Section) {
            if (entry.name == targetSection) {
                if (sectionLine < 0) sectionLine = entry.index
            } else if (sectionLine >= 0) {
                // 已找到目标节：遇到下一个节即结束
                sectionEnd = entry.index
                break
            }
            continue
        }
        if (entry !is IniLineEntry.Kv) continue
        if (sectionLine < 0 || entry.section != targetSection) continue
        if (entry.key.lowercase() == key.lowercase()) {
            keyLine = entry.index
            keySep = entry.sep
            keyRawName = entry.rawKey
        }
    }

    val isEmpty = value.trim().isEmpty()

    if (keyLine >= 0) {
        if (isEmpty) {
            // 清空非必填字段 → 删除该行（游戏对空值行行为未知，不留空值）
            lines.removeAt(keyLine)
        } else {
            // 替换生效行：保留缩进、原分隔符风格与文件原键名写法（中文显示层保持中文键）
            val indent = Regex("""^(\s*)""").find(lines[keyLine])?.groupValues?.get(1) ?: ""
            val sepText = if (keySep == '=') " = " else ": "
            lines[keyLine] = "$indent$keyRawName$sepText$value"
        }
    } else if (isEmpty) {
        // 键不存在且清空：无操作（不创建空值行）
        return content
    } else if (sectionLine >= 0) {
        // 节存在：插入到节内最后一个非空行之后（保留节间空行分隔）；中文模式用中文键
        var insertAt = sectionEnd
        while (insertAt > sectionLine + 1 && lines[insertAt - 1].trim().isEmpty()) insertAt--
        val displayKey = enToZh?.invoke(key) ?: key
        lines.add(insertAt, "$displayKey: $value")
    } else {
        // 节不存在：追加新节到文件尾（前面补空行分隔）
        val displayKey = enToZh?.invoke(key) ?: key
        val displayValue =
            if (enToZh != null && Regex("""^(true|false)$""", RegexOption.IGNORE_CASE).containsMatchIn(value)) {
                enToZh(value) ?: value
            } else value
        while (lines.isNotEmpty() && lines[lines.size - 1].trim().isEmpty()) lines.removeAt(lines.size - 1)
        if (lines.isNotEmpty()) lines.add("")
        lines.add("[$sectionName]")
        lines.add("$displayKey: $displayValue")
    }
    var out = if (crlf) lines.joinToString("\r\n") else lines.joinToString("\n")
    // 保留原文件的结尾换行（push/pop 会丢失它）
    if (content.endsWith("\n") && !out.endsWith("\n")) out += if (crlf) "\r\n" else "\n"
    return out
}

/** 下一个可用炮塔节名（按已有 [turret_N] 最大编号 +1；无编号节从 1 起） */
fun nextTurretSectionName(content: String): String {
    var max = 0
    for (m in Regex("""^\s*\[turret[_-](\d+)\]""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        .findAll(content)
    ) {
        m.groupValues[1].toIntOrNull()?.let { if (it > max) max = it }
    }
    return "turret_${max + 1}"
}

/** 新建炮塔节（带 x/y 默认行，游戏需要坐标才能定位炮塔） */
fun appendTurretSection(content: String, sectionName: String): String {
    val crlf = content.contains("\r\n")
    val lines = content.split(Regex("""\r?\n""")).toMutableList()
    while (lines.isNotEmpty() && lines[lines.size - 1].trim().isEmpty()) lines.removeAt(lines.size - 1)
    if (lines.isNotEmpty()) lines.add("")
    lines.add("[$sectionName]")
    lines.add("x: 0")
    lines.add("y: 0")
    var out = if (crlf) lines.joinToString("\r\n") else lines.joinToString("\n")
    if (content.endsWith("\n") && !out.endsWith("\n")) out += if (crlf) "\r\n" else "\n"
    return out
}

/** 删除整个节（节头到下一节前；找不到原样返回）。用于删除炮塔实例。 */
fun removeUnitSection(content: String, sectionName: String, options: ApplyUnitFormOptions = ApplyUnitFormOptions()): String {
    val crlf = content.contains("\r\n")
    val lines = content.split(Regex("""\r?\n""")).toMutableList()
    val target = sectionName.lowercase()
    var start = -1
    var end = lines.size
    var inTriple = false
    for (i in lines.indices) {
        val line = lines[i]
        if (inTriple) {
            if (flipsTripleQuote(line)) inTriple = false
            continue
        }
        if (flipsTripleQuote(line)) {
            inTriple = true
            continue
        }
        val sec = SECTION_RE.find(line) ?: continue
        val name = toEnKey(sec.groupValues[1].trim(), options.zhToEn).lowercase()
        if (start < 0 && name == target) {
            start = i
            continue
        }
        if (start >= 0) {
            end = i
            break
        }
    }
    if (start < 0) return content
    lines.subList(start, end).clear()
    var out = if (crlf) lines.joinToString("\r\n") else lines.joinToString("\n")
    if (content.endsWith("\n") && !out.endsWith("\n")) out += if (crlf) "\r\n" else "\n"
    return out
}
