package com.coldmint.rust.core.semanticChecks

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * 声明式自定义检查规则（移植自 semanticChecks/customRules.ts + ruleSchema.ts）：
 * 高级用户可在项目 rules 目录下放 .json 检查规则文件，被语义检查器框架加载生效。
 *
 * 安全边界：**只支持声明式规则，不提供任何脚本执行环境**。
 * 规则只能描述「键值匹配 + 数值/枚举/正则/引用校验」，不能执行任意代码——
 * 恶意规则文件最多产生误报，无法读写文件或执行命令。
 *
 * 规则文件 schema（formatVersion 1）：
 * ```
 * {
 *   "formatVersion": 1,
 *   "name": "我的规则集",
 *   "rules": [
 *     { "id": "maxHp-range", "title": "血量范围", "section": "core",
 *       "key": "maxHp", "severity": "warning",
 *       "check": { "type": "numeric-range", "min": 1, "max": 10000 } }
 *   ]
 * }
 * ```
 */

enum class CustomCheckType {
    NUMERIC_RANGE,
    REQUIRED_KEY,
    FORBIDDEN_VALUE,
    ENUM_VALUE,
    REGEX_MATCH;

    companion object {
        /** JSON 里的类型名（与原 TS 版一致的 kebab-case） */
        fun fromJsonName(name: String): CustomCheckType? = when (name) {
            "numeric-range" -> NUMERIC_RANGE
            "required-key" -> REQUIRED_KEY
            "forbidden-value" -> FORBIDDEN_VALUE
            "enum-value" -> ENUM_VALUE
            "regex-match" -> REGEX_MATCH
            else -> null
        }
    }
}

data class CustomRule(
    val id: String,
    val title: String,
    val description: String? = null,
    /** 匹配节（小写；省略 = 任意节；中文节名经词典回译匹配） */
    val section: String? = null,
    /** 匹配键（英文键或中文键） */
    val key: String? = null,
    /** error | warning | info（默认 warning：用户规则误报时不至于拦住打包） */
    val severity: SemanticSeverity = SemanticSeverity.WARNING,
    val check: CustomCheck
)

data class CustomCheck(
    val type: CustomCheckType,
    val min: Double? = null,
    val max: Double? = null,
    val values: List<String>? = null,
    val pattern: String? = null
)

data class CustomRuleSet(
    val formatVersion: Int,
    val name: String,
    val rules: List<CustomRule>
)

/** 项目规则文件（含来源与校验错误） */
data class ProjectRuleSet(
    val file: String,
    val name: String,
    val rules: List<CustomRule>
)

/** 规则集校验结果 */
sealed class RuleSetValidation {
    data class Ok(val set: CustomRuleSet) : RuleSetValidation()
    data class Failed(val errors: List<String>) : RuleSetValidation()
}

/** 规则 id 规则：字母数字下划线连字符，1-64 字符（防特殊字符混入配置键） */
private val RULE_ID_RE = Regex("""^[A-Za-z0-9_-]{1,64}$""")
private val SEVERITIES = setOf("error", "warning", "info")
private val CHECK_TYPE_NAMES =
    listOf("numeric-range", "required-key", "forbidden-value", "regex-match", "enum-value")

/** 规则集校验：返回人类可读的错误列表（空 = 通过）。零依赖纯函数。 */
fun validateRuleSet(input: JsonObject?): RuleSetValidation {
    val errors = mutableListOf<String>()
    if (input == null || !input.isJsonObject) {
        return RuleSetValidation.Failed(listOf("根节点必须是 JSON 对象"))
    }
    val raw = input
    if (raw.get("formatVersion")?.takeIf { it.isJsonPrimitive }?.asInt != 1) {
        errors.add("formatVersion 必须为 1")
    }
    val name = raw.get("name")?.takeIf { it.isJsonPrimitive }?.asString
    if (name.isNullOrBlank()) errors.add("name（规则集名称）不能为空")
    val rulesArr = raw.get("rules")
    if (rulesArr == null || !rulesArr.isJsonArray) {
        errors.add("rules 必须是一个数组")
        return RuleSetValidation.Failed(errors)
    }
    val seen = mutableSetOf<String>()
    val rules = mutableListOf<CustomRule>()
    rulesArr.asJsonArray.forEachIndexed { i, element ->
        val prefix = "rules[$i]"
        if (element == null || !element.isJsonObject) {
            errors.add("$prefix 必须是对象")
            return@forEachIndexed
        }
        val r = element.asJsonObject
        val id = r.get("id")?.takeIf { it.isJsonPrimitive }?.asString
        if (id.isNullOrBlank() || !RULE_ID_RE.containsMatchIn(id)) {
            errors.add("$prefix.id 必须匹配 ^[A-Za-z0-9_-]{1,64}$（当前：$id）")
        } else if (seen.contains(id)) {
            errors.add("$prefix.id「$id」重复")
        } else {
            seen.add(id)
        }
        val title = r.get("title")?.takeIf { it.isJsonPrimitive }?.asString
        if (title.isNullOrBlank()) errors.add("$prefix.title 不能为空")
        val severityName = r.get("severity")?.takeIf { it.isJsonPrimitive }?.asString
        val severity = when (severityName?.lowercase()) {
            null, "" -> SemanticSeverity.WARNING
            "error" -> SemanticSeverity.ERROR
            "warning" -> SemanticSeverity.WARNING
            "info" -> SemanticSeverity.INFO
            else -> {
                errors.add("$prefix.severity 必须是 error/warning/info（当前：$severityName）")
                SemanticSeverity.WARNING
            }
        }
        val checkObj = r.get("check")?.takeIf { it.isJsonObject }?.asJsonObject
        if (checkObj == null) {
            errors.add("$prefix.check 必须是对象")
            return@forEachIndexed
        }
        val typeName = checkObj.get("type")?.takeIf { it.isJsonPrimitive }?.asString
        val type = typeName?.let { CustomCheckType.fromJsonName(it) }
        if (type == null) {
            errors.add("$prefix.check.type 必须是 ${CHECK_TYPE_NAMES.joinToString("/")}（当前：$typeName）")
            return@forEachIndexed
        }
        var min: Double? = null
        var max: Double? = null
        if (checkObj.get("min")?.isJsonPrimitive == true) min = checkObj.get("min").asDouble
        if (checkObj.get("max")?.isJsonPrimitive == true) max = checkObj.get("max").asDouble
        if (type == CustomCheckType.NUMERIC_RANGE && min == null && max == null) {
            errors.add("$prefix.check: numeric-range 需要 min 或 max 至少一个")
        }
        val values = checkObj.get("values")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.map { it.asString } ?: emptyList()
        if ((type == CustomCheckType.FORBIDDEN_VALUE || type == CustomCheckType.ENUM_VALUE) && values.isEmpty()) {
            errors.add("$prefix.check: $typeName 需要 values 列表")
        }
        val pattern = checkObj.get("pattern")?.takeIf { it.isJsonPrimitive }?.asString
        if (type == CustomCheckType.REGEX_MATCH && pattern.isNullOrBlank()) {
            errors.add("$prefix.check: regex-match 需要 pattern")
        }
        rules.add(
            CustomRule(
                id = id ?: "invalid_$i",
                title = title ?: "未命名规则",
                description = r.get("description")?.takeIf { it.isJsonPrimitive }?.asString,
                section = r.get("section")?.takeIf { it.isJsonPrimitive }?.asString,
                key = r.get("key")?.takeIf { it.isJsonPrimitive }?.asString,
                severity = severity,
                check = CustomCheck(type, min, max, values.ifEmpty { null }, pattern)
            )
        )
    }
    return if (errors.isEmpty()) {
        RuleSetValidation.Ok(CustomRuleSet(formatVersion = 1, name = name ?: "", rules = rules))
    } else {
        RuleSetValidation.Failed(errors)
    }
}

/** 键匹配（双向回译）：规则 key 与文件键都可能用中文（中文显示层）；
 * 四个方向任一命中即匹配——原文相等 / 文件键回译 / 规则键回译 / 双方回译 */
private fun keyMatches(kvKey: String, ruleKey: String, ctx: SemanticCheckContext?): Boolean {
    val kvLower = kvKey.lowercase()
    val ruleLower = ruleKey.lowercase()
    if (kvLower == ruleLower) return true
    val kvEn = toEnKey(kvKey, ctx?.zhToEn).lowercase()
    if (kvEn == ruleLower) return true
    val ruleEn = toEnKey(ruleKey, ctx?.zhToEn).lowercase()
    return kvLower == ruleEn || kvEn == ruleEn
}

/** 执行一组自定义规则（config 为设置配置：custom: 前缀键显式 false 时跳过；
 * 缺省/未配置 = 全部执行——保存的规则默认生效，开关在设置里显式关闭） */
fun runCustomRules(
    content: String,
    rules: List<CustomRule>,
    ctx: SemanticCheckContext?,
    config: Map<String, Boolean>? = null
): List<SemanticIssue> {
    val issues = mutableListOf<SemanticIssue>()
    val ini = getIni(ctx, content)
    if (ini.sections.isEmpty()) return issues
    for (rule in rules) {
        val ruleKey = "custom:${rule.id}"
        if (config != null && config[ruleKey] == false) continue
        val severity = rule.severity
        // 节过滤：规则 section 支持中文，双向回译后比对（[核心] ↔ core）。
        // 规则里的节名是「节位置」——用 sectionWordEn（节名表优先），不能用
        // toEnKey 的键位置词典（炮塔→键 c_turret_t1 会与节名 turret 失配）
        val sectionFilter = rule.section?.lowercase()
        val sectionFilterEn = rule.section?.let { sectionWordEn(it, ctx).lowercase() }
        for (section in ini.sections) {
            val secLower = sectionEnName(section, ctx)
            if (sectionFilter != null &&
                secLower != sectionFilter &&
                section.name.lowercase() != sectionFilter &&
                secLower != sectionFilterEn
            ) continue
            if (rule.check.type == CustomCheckType.REQUIRED_KEY) {
                // 节内必须存在该键（键匹配：原文或回译）
                val ruleKeyText = rule.key
                if (ruleKeyText != null && section.kvs.none { keyMatches(it.key, ruleKeyText, ctx) }) {
                    issues.add(
                        SemanticIssue(
                            line = section.startLine,
                            message = "规则「${rule.title}」：节 [${section.name}] 缺少必需键「$ruleKeyText」",
                            severity = severity,
                            suggestion = "在节 [${section.name}] 内添加 $ruleKeyText: ...",
                            ruleId = ruleKey
                        )
                    )
                }
                continue
            }
            for (kv in section.kvs) {
                val ruleKeyText = rule.key
                if (ruleKeyText != null && !keyMatches(kv.key, ruleKeyText, ctx)) continue
                val value = kv.value.trim()
                val c = rule.check
                var message: String? = null
                var suggestion = ""
                when (c.type) {
                    CustomCheckType.NUMERIC_RANGE -> {
                        val n = toNumber(value)
                        if (n != null) {
                            if (c.min != null && n < c.min) {
                                message = "规则「${rule.title}」：${kv.key} = $value 小于下限 ${fmtNum(c.min)}"
                                suggestion = "把值改到 ≥ ${fmtNum(c.min)}"
                            } else if (c.max != null && n > c.max) {
                                message = "规则「${rule.title}」：${kv.key} = $value 大于上限 ${fmtNum(c.max)}"
                                suggestion = "把值改到 ≤ ${fmtNum(c.max)}"
                            }
                        }
                    }
                    CustomCheckType.FORBIDDEN_VALUE -> {
                        val lower = value.lowercase()
                        val hit = (c.values ?: emptyList()).find { it.lowercase() == lower }
                        if (hit != null) {
                            message = "规则「${rule.title}」：${kv.key} 的值「$value」在禁用列表中"
                            val others = (c.values ?: emptyList())
                                .filter { it.lowercase() != lower }
                                .take(3)
                                .joinToString("、")
                            suggestion = "换成允许的值（如 ${others.ifEmpty { "其他值" }}）"
                        }
                    }
                    CustomCheckType.ENUM_VALUE -> {
                        val allowed = (c.values ?: emptyList()).map { it.lowercase() }
                        if (!allowed.contains(value.lowercase())) {
                            message = "规则「${rule.title}」：${kv.key} 的值「$value」不在允许列表中"
                            suggestion = "必须是：${(c.values ?: emptyList()).joinToString("、")}"
                        }
                    }
                    CustomCheckType.REGEX_MATCH -> {
                        val pattern = c.pattern
                        if (!pattern.isNullOrEmpty()) {
                            val re = try {
                                Regex("""^(?:$pattern)$""")
                            } catch (e: Exception) {
                                null // 校验已拦，防御性跳过
                            }
                            if (re != null && !re.containsMatchIn(value)) {
                                message = "规则「${rule.title}」：${kv.key} 的值「$value」不匹配 $pattern"
                                suggestion = "按规则要求修正该值"
                            }
                        }
                    }
                    CustomCheckType.REQUIRED_KEY -> {
                        // 已在节级处理
                    }
                }
                if (message != null) {
                    issues.add(
                        SemanticIssue(
                            line = kv.line,
                            message = message,
                            severity = severity,
                            suggestion = suggestion,
                            ruleId = ruleKey,
                            evidence = value
                        )
                    )
                }
            }
        }
    }
    return issues
}

/** 数字展示：整数值去掉小数点（1.0 → 1） */
private fun fmtNum(n: Double): String =
    if (n == Math.floor(n) && !n.isInfinite()) n.toLong().toString() else n.toString()

/** 在单段文本上试运行规则集（「试运行」用；不依赖任何项目数据） */
fun runCustomRulesOnText(content: String, set: CustomRuleSet): List<SemanticIssue> =
    runCustomRules(content, set.rules, null)

/** 项目规则加载结果 */
class ProjectRuleLoadResult {
    val sets = mutableListOf<ProjectRuleSet>()
    /** 校验失败的文件与错误（界面展示，提示用户修正） */
    val errors = mutableListOf<Pair<String, List<String>>>()
}

/**
 * 加载项目 rules/ 目录下的全部 .json 规则文件：
 * 单个文件损坏只影响该文件（收集错误，不中断其它文件）；
 * 跨文件重复规则 id 会互相干扰开关/去重，作为错误提示用户改名。
 *
 * @param rulesDir 项目内 rules 目录（不存在视为无规则，正常情况）
 */
fun loadProjectRuleSets(rulesDir: File): ProjectRuleLoadResult {
    val result = ProjectRuleLoadResult()
    if (!rulesDir.isDirectory) return result // 没有 rules/ 目录：正常情况
    val files = rulesDir.listFiles { f -> f.isFile && Regex("""\.json$""", RegexOption.IGNORE_CASE).containsMatchIn(f.name) }
        ?: return result
    val seenIds = mutableMapOf<String, String>() // id → 首个出现的文件
    for (f in files) {
        val rel = "rules/${f.name}"
        try {
            val parsed = JsonParser.parseString(f.readText(Charsets.UTF_8))
            val v = validateRuleSet(parsed as? JsonObject)
            when (v) {
                is RuleSetValidation.Ok -> {
                    // 跨文件重复 id：开关会互相干扰，报错提示改名（本集仍然加载）
                    for (r in v.set.rules) {
                        val prev = seenIds[r.id]
                        if (prev != null) {
                            result.errors.add(
                                rel to listOf("规则 id「${r.id}」与 $prev 重复，开关会互相干扰，请改名")
                            )
                        } else {
                            seenIds[r.id] = rel
                        }
                    }
                    result.sets.add(ProjectRuleSet(file = rel, name = v.set.name, rules = v.set.rules))
                }
                is RuleSetValidation.Failed -> result.errors.add(rel to v.errors)
            }
        } catch (err: Exception) {
            result.errors.add(rel to listOf("读取/解析失败：${err.message}"))
        }
    }
    return result
}
