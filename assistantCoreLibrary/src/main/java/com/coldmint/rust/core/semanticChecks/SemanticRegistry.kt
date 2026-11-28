package com.coldmint.rust.core.semanticChecks

import com.coldmint.rust.core.debug.LogCat

/**
 * 语义检查器注册表与统一入口（移植自 semanticChecks/registry.ts + index.ts）：
 * - ALL_SEMANTIC_CHECKERS：16 个专项检查器；
 * - 配置：每个检查器可单独开关（settings.semanticCheckers: Map<ruleId, Boolean>）；
 * - 清洗：合并用户配置时只接受已知规则 id，未知 id 忽略（防脏数据）。
 */

/** 全部语义检查器（顺序即执行顺序） */
val ALL_SEMANTIC_CHECKERS: List<SemanticChecker> = listOf(
    CheckFile,
    CheckKeyTypos,
    CheckPositiveCoreStats,
    CheckPositiveMovementSpeed,
    CheckPositiveRotateTurnSpeed,
    CheckProjectileLifecycle,
    CheckProjectileRangeSemantics,
    CheckAttachmentPosition,
    CheckDrawLayerEnum,
    CheckGraphicsShadowOffset,
    CheckLogicBooleanPrecedence,
    CheckEventTimingSemantics,
    CheckResourceHudSemantics,
    CheckRiskyUnitReferenceSemantics,
    CheckActionReferences,
    CheckVersionCompatibility
)

/** 运行选项 */
class SemanticCheckOptions(
    /** 要运行的规则 id 集合；缺省 = 全部启用中的规则（由调用方过滤后传入） */
    val ruleIds: Set<String>? = null,
    val ctx: SemanticCheckContext? = null,
    /** 项目自定义规则（声明式；默认执行） */
    val customRules: List<CustomRule>? = null,
    /** 设置配置（custom: 前缀键显式 false 时对应规则跳过；缺省 = 全部执行） */
    val customRuleConfig: Map<String, Boolean>? = null
)

/** 默认配置：全部 defaultOn 的检查器开启 */
fun defaultSemanticCheckerConfig(): MutableMap<String, Boolean> {
    val out = linkedMapOf<String, Boolean>()
    for (c in ALL_SEMANTIC_CHECKERS) out[c.id] = c.defaultOn
    return out
}

/** 清洗用户配置：只保留已知规则 id 的布尔值（未知 id/非布尔忽略）。
 * custom: 前缀是项目自定义规则（动态加载，不在此清单内）：
 * 保留用户配置里的 custom: 布尔值，避免清洗时丢开关 */
fun sanitizeCheckerConfig(input: Map<String, Boolean>?): Map<String, Boolean> {
    val base = defaultSemanticCheckerConfig()
    if (input.isNullOrEmpty()) return base
    for (c in ALL_SEMANTIC_CHECKERS) {
        val v = input[c.id]
        if (v != null) base[c.id] = v
    }
    for ((k, v) in input) {
        if (k.startsWith("custom:")) base[k] = v
    }
    return base
}

/** 启用的规则 id 集合（config 为清洗后的开关表） */
fun enabledRuleIds(config: Map<String, Boolean>?): Set<String> {
    val effective = config ?: defaultSemanticCheckerConfig()
    return ALL_SEMANTIC_CHECKERS.filter { effective[it.id] != false }.map { it.id }.toSet()
}

/** 运行启用的语义检查器（ruleIds 缺省 = 全部启用；异常检查器隔离）。
 * dont_load: true 的文件（官方模板/槽位文件标记不加载）跳过全部检查。
 * 解析只做一次，经 ctx.parsed 共享给全部检查器（16 个检查器 × 全文扫描
 * 是 O(16n)，共享后是 O(n) + 各检查器 O(n)）。 */
fun runSemanticChecks(content: String, options: SemanticCheckOptions = SemanticCheckOptions()): List<SemanticIssue> {
    val ruleIds = options.ruleIds ?: enabledRuleIds(null)
    val issues = mutableListOf<SemanticIssue>()
    // 官方「不加载」标记（模板/槽位文件）：检查结果无意义，整体跳过
    //（i 标志 + 容忍行尾注释：DONT_LOAD: TRUE #模板 同样命中）
    if (Regex(
            """^\s*dont_load\s*:\s*(?:true|1|真)\s*(?:[ \t]+#.*)?$""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
        ).containsMatchIn(content)
    ) return issues
    // 共享解析结果（检查器用 getIni(ctx, content) 取，不再各自重扫全文）
    val ctx = options.ctx ?: SemanticCheckContext()
    ctx.parsed = parseIni(content)
    for (checker in ALL_SEMANTIC_CHECKERS) {
        if (!ruleIds.contains(checker.id)) continue
        try {
            issues.addAll(checker.check(content, ctx))
        } catch (err: Exception) {
            // 检查器内部异常不中断整体检查（数据边界防御：畸形内容不应让所有检查失效）
            LogCat.w("semanticChecks", "检查器 ${checker.id} 执行失败，已跳过:${err.message}")
        }
    }
    // 项目自定义规则（声明式；单个规则异常同样隔离，不中断其它规则。
    // 自定义规则默认开启，设置里显式关闭后跳过）
    if (!options.customRules.isNullOrEmpty()) {
        try {
            issues.addAll(runCustomRules(content, options.customRules, ctx, options.customRuleConfig))
        } catch (err: Exception) {
            LogCat.w("semanticChecks", "自定义规则执行失败，已跳过:${err.message}")
        }
    }
    return issues
}

/** 行起始偏移表（编辑器诊断与质检清单共用；单趟 O(n)） */
fun semanticLineStarts(content: String): IntArray {
    val starts = mutableListOf(0)
    for (i in content.indices) {
        if (content[i] == '\n') starts.add(i + 1)
    }
    return starts.toIntArray()
}

/** 偏移量 → 行号（1 基；二分查找） */
fun lineNumberAtOffset(starts: IntArray, offset: Int): Int {
    var lo = 0
    var hi = starts.size - 1
    while (lo < hi) {
        val mid = (lo + hi + 1) shr 1
        if (starts[mid] <= offset) lo = mid else hi = mid - 1
    }
    return lo + 1
}
