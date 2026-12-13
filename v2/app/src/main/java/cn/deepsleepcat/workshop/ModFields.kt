package cn.deepsleepcat.workshop

/**
 * 模组说明字段定义。
 * [key] 为文件中的键名，[label] 为显示名，[help] 为释义（仅供界面展示，永远不写入文件），[example] 为示例值。
 */
data class ModField(
    val key: String,
    val label: String,
    val help: String,
    val example: String,
)

/**
 * mod-info.txt 的字段元数据、搜索与 [mod] 段读写。纯 Kotlin，不依赖 Android API。
 *
 * - 只读写 [mod] 段内的 `key=value` 或 `key:value`。源码只认规范键名（[ModField.key]），
 *   忽略大小写与两端空白；中文标签与别名只用于 [search]，不参与解析与写入。
 * - 以 `;` 或 `#` 开头的行是注释：解析时跳过，写入时原样保留。
 * - [set] 只修改目标字段的值；换行符、未知字段、注释、空白与其他段保持不变。
 * - 字段缺失时补入 [mod] 段（段也缺失时追加到文件末尾）；释义不会写入文件。
 */
object ModFields {

    private const val MOD_HEADER = "[mod]"

    private class Entry(val field: ModField, val aliases: List<String>)

    private val entries: List<Entry> = listOf(
        Entry(
            ModField("mod", "模组信息", "模组信息段的头部，其下放置各字段。", "[mod]"),
            listOf("模组段", "section"),
        ),
        Entry(
            ModField("title", "模组名称", "模组在列表中显示的名称。", "山谷二号"),
            listOf("标题", "名称", "名字", "模组名", "name"),
        ),
        Entry(
            ModField("description", "模组说明", "模组的简短说明。", "新的说明 🌿"),
            listOf("说明", "描述", "简介", "介绍", "desc"),
        ),
        Entry(
            ModField("author", "作者", "模组作者的署名。", "山谷工坊"),
            listOf("作者名", "制作人", "by"),
        ),
        Entry(
            ModField("version", "模组版本", "模组自身的版本号。", "1.0.0"),
            listOf("版本", "版本号", "ver"),
        ),
        Entry(
            ModField("minVersion", "最低游戏版本", "运行该模组所需的最低游戏版本。", "1.15"),
            listOf("最低版本", "最低版本号", "最低要求版本", "要求版本", "兼容版本", "minimum version", "requires"),
        ),
    )

    /** 全部字段，顺序固定。 */
    val all: List<ModField> = entries.map { it.field }

    /**
     * 判断一行属于哪个字段。注释、空行、其他段头、未知键返回 null；`[mod]` 段头返回 mod 字段。
     */
    fun forLine(line: String): ModField? {
        val text = fold(line).trim()
        if (text.isEmpty() || isComment(text)) return null
        if (text.startsWith("[")) {
            return if (text.lowercase() == MOD_HEADER) sectionField() else null
        }
        val idx = separatorIndex(text)
        if (idx < 0) return null
        return findField(text.substring(0, idx), includeSection = false)
    }

    /**
     * 模糊搜索字段，支持中英文、别名、忽略大小写与空白，并匹配释义。
     * 按匹配度排序；空查询返回全部字段。
     */
    fun search(query: String): List<ModField> {
        val q = normalize(query)
        if (q.isEmpty()) return all
        return entries
            .mapIndexed { index, entry -> Triple(score(q, entry), index, entry.field) }
            .filter { it.first > 0 }
            .sortedWith(compareByDescending<Triple<Int, Int, ModField>> { it.first }.thenBy { it.second })
            .map { it.third }
    }

    /** 读取 [mod] 段中某字段的值（已去除首尾空白）；不存在时返回空字符串。 */
    fun value(text: String, key: String): String {
        val field = requireField(key)
        val lines = splitLines(text)
        val range = modSection(lines) ?: return ""
        if (field.key == "mod") return MOD_HEADER
        for (i in range) {
            val kv = parseKeyValue(content(lines[i])) ?: continue
            if (kv.field.key == field.key) return kv.value
        }
        return ""
    }

    /**
     * 返回设置了字段值后的全文。只改动 [mod] 段内的目标字段（保留其原有键名写法与分隔符），
     * 缺失时补入 [mod] 段，其余内容逐字节保留。值不能包含换行，但首尾空格原样保留。
     */
    fun set(text: String, key: String, value: String): String {
        val field = requireField(key)
        val newline = if (text.contains("\r\n")) "\r\n" else "\n"
        val lines = splitLines(text)
        if (field.key == "mod") {
            return if (modSection(lines) != null) text else appendSection(text, newline, null)
        }
        val clean = validateValue(value)
        val range = modSection(lines) ?: return appendSection(text, newline, "${field.key}=$clean")

        for (i in range) {
            val kv = parseKeyValue(content(lines[i])) ?: continue
            if (kv.field.key == field.key) {
                lines[i] = kv.prefix + clean + terminator(lines[i])
                return lines.joinToString("")
            }
        }

        // 字段缺失：插入到 [mod] 段最后一个非空行之后，避免落在段末空行或下一段之后。
        val last = range.lastOrNull { content(lines[it]).isNotBlank() }
        val insertAt = if (last != null) last + 1 else range.first
        if (insertAt > 0 && !lines[insertAt - 1].endsWith("\n")) {
            lines[insertAt - 1] = lines[insertAt - 1] + newline
        }
        lines.add(insertAt, "${field.key}=$clean$newline")
        return lines.joinToString("")
    }

    // ---- 内部实现 ----

    private class KeyValue(val field: ModField, val prefix: String, val value: String)

    private fun sectionField(): ModField = entries.first { it.field.key == "mod" }.field

    private fun score(q: String, entry: Entry): Int {
        var best = 0
        for (name in listOf(entry.field.key, entry.field.label) + entry.aliases) {
            best = maxOf(best, matchScore(q, normalize(name)))
        }
        if (normalize(entry.field.help).contains(q)) best = maxOf(best, 20)
        return best
    }

    private fun matchScore(q: String, n: String): Int = when {
        n.isEmpty() -> 0
        n == q -> 100
        n.startsWith(q) -> 80
        n.contains(q) -> 60
        isSubsequence(q, n) -> 30
        else -> 0
    }

    private fun isSubsequence(q: String, n: String): Boolean {
        var i = 0
        for (c in n) if (i < q.length && c == q[i]) i++
        return i == q.length
    }

    /** 按规范键名查找字段：忽略大小写与两端空白，不匹配任何别名。 */
    private fun findField(keyText: String, includeSection: Boolean): ModField? {
        val n = fold(keyText).trim().lowercase()
        if (n.isEmpty()) return null
        return entries.firstOrNull { e ->
            (includeSection || e.field.key != "mod") && e.field.key.lowercase() == n
        }?.field
    }

    private fun requireField(key: String): ModField =
        findField(key, includeSection = true) ?: throw IllegalArgumentException("未知字段: $key")

    /** 解析 key=value 行；注释、段头、未知键返回 null。value 取自原文，保留 prefix 以便原样写回。 */
    private fun parseKeyValue(line: String): KeyValue? {
        val folded = fold(line)
        val trimmed = folded.trimStart()
        if (trimmed.isEmpty() || isComment(trimmed) || trimmed.startsWith("[")) return null
        val idx = separatorIndex(folded)
        if (idx < 0) return null
        val field = findField(folded.substring(0, idx), includeSection = false) ?: return null
        val rest = line.substring(idx + 1)
        val valueStart = idx + 1 + (rest.length - rest.trimStart().length)
        return KeyValue(field, line.substring(0, valueStart), rest.trim())
    }

    /** 返回 [mod] 段正文的行号区间（不含段头）；没有 [mod] 段返回 null。 */
    private fun modSection(lines: List<String>): IntRange? {
        var start = -1
        for (i in lines.indices) {
            val t = fold(content(lines[i])).trim()
            if (start < 0) {
                if (t.lowercase() == MOD_HEADER) start = i + 1
            } else if (t.startsWith("[") && t.endsWith("]")) {
                return start until i
            }
        }
        return if (start < 0) null else start until lines.size
    }

    private fun appendSection(text: String, newline: String, line: String?): String {
        val sb = StringBuilder(text)
        if (text.isNotEmpty() && !text.endsWith("\n")) sb.append(newline)
        sb.append(MOD_HEADER).append(newline)
        if (line != null) sb.append(line).append(newline)
        return sb.toString()
    }

    /** 校验写入值：不允许换行；首尾空格保留（读取时由 [value] 去除）。 */
    private fun validateValue(value: String): String {
        require(!value.contains('\n') && !value.contains('\r')) { "值不能包含换行" }
        return value
    }

    /** 按行切分，每个元素保留行尾换行符，拼接即得原文。 */
    private fun splitLines(text: String): MutableList<String> {
        val out = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val nl = text.indexOf('\n', start)
            if (nl < 0) {
                out.add(text.substring(start))
                break
            }
            out.add(text.substring(start, nl + 1))
            start = nl + 1
        }
        return out
    }

    private fun terminator(line: String): String = when {
        line.endsWith("\r\n") -> "\r\n"
        line.endsWith("\n") -> "\n"
        else -> ""
    }

    private fun content(line: String): String = line.removeSuffix(terminator(line))

    private fun isComment(trimmed: String): Boolean = trimmed.startsWith(";") || trimmed.startsWith("#")

    private fun separatorIndex(s: String): Int = s.indexOfFirst { it == '=' || it == ':' }

    /** 全角字符折叠为半角（1:1 映射，下标保持不变）。 */
    private fun fold(s: String): String = buildString(s.length) {
        for (c in s) {
            append(
                when {
                    c == '\u3000' -> ' '
                    c in '\uFF01'..'\uFF5E' -> (c.code - 0xFEE0).toChar()
                    else -> c
                }
            )
        }
    }

    private fun normalize(s: String): String =
        fold(s).trim().lowercase().filterNot { it.isWhitespace() || it == '_' || it == '-' }
}
