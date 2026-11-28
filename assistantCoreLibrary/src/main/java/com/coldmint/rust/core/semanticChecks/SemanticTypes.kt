package com.coldmint.rust.core.semanticChecks

/**
 * 语义检查器框架类型（移植自手机工程 semanticChecks/types.ts）：
 * 每个检查器是一个可独立开关的规则，输出统一格式
 * （文件 + 行号 + 原因 + 修复建议 + 证据），供编辑器波浪线、
 * AI 写后自动质检、手动全量检查共用。
 *
 * 设计：检查器都是同步纯函数（content + ctx），便于测试与串行执行；
 * 需要项目级数据的规则（单位引用等）通过 ctx 注入可选数据，
 * 拿不到数据时跳过引用类检查（降级，不影响其它规则）。
 */

/** 严重度 */
enum class SemanticSeverity {
    ERROR,
    WARNING,
    INFO
}

/** 单条检查结果：行号（1 基）+ 原因 + 严重度 + 修复建议 + 规则 id + 证据（该行原文） */
data class SemanticIssue(
    val line: Int,
    val message: String,
    val severity: SemanticSeverity,
    val suggestion: String,
    /** 规则 id（注册表中的检查器 id） */
    val ruleId: String,
    /** 证据：触发问题的原文（UI 展示「证据」列） */
    val evidence: String? = null
)

/** 代码表查询结果（findCode 的返回；字段与 CodeInfo 对齐但解耦 Room） */
data class CodeLookupResult(
    val type: String,
    val description: String? = null,
    val demo: String? = null,
    val addVersion: Int? = null,
    val removeVersion: Int? = null
)

/** 值类型查询结果（findType 的返回；只需 type/list 字段） */
data class ValueTypeLookupResult(
    val name: String,
    val type: String,
    val rule: String? = null,
    val list: String? = null
)

/**
 * 检查器上下文：代码表查询 + 可选的跨文件数据。
 * 全部字段可空/可缺省——缺什么就跳过对应类别的检查（降级不误报）。
 */
class SemanticCheckContext(
    /** 键 → 代码表条目（大小写不敏感由实现方保证；版本字段供版本兼容检查） */
    val findCode: ((key: String) -> CodeLookupResult?)? = null,
    /** 值类型查询（枚举 list 等） */
    val findType: ((type: String) -> ValueTypeLookupResult?)? = null,
    /** 中文显示层回译（中文键/值 → 英文） */
    val zhToEn: ((key: String) -> String?)? = null,
    /** 键名位置回译（键名译名表优先，回落 zhToEn） */
    val keyZhToEn: ((key: String) -> String?)? = null,
    /** 节名译名表（节名单词 → 英文节名，来自 section.json 的 translate） */
    val sectionZhToEn: Map<String, String> = emptyMap(),
    /** 项目内单位名集合（危险引用/action 引用检查用；缺省跳过引用类检查） */
    val unitNames: Set<String>? = null,
    /** 项目内全部 [projectile_*] 弹体节名集合（跨文件弹体引用检查用；缺省只查本文件） */
    val projectProjectiles: Set<String>? = null,
    /** 当前文件路径/文件名（checkFile 区分 .template 模板文件用；缺省按单位文件处理） */
    val file: String? = null,
    /** 代码表全部英文键（键名拼写检查的候选池；缺省跳过拼写检查） */
    val codes: List<String>? = null,
    /** 当前项目目标游戏版本号（版本兼容检查用；null = 最新版本语义，由调用方解析） */
    val targetVersionNumber: Int? = null,
    /** 版本号 → 版本名（版本兼容提示展示用） */
    val versionNumberToName: ((Int) -> String?)? = null,
    /** 共享解析结果（runSemanticChecks 注入，避免每个检查器重复扫描全文；检查器用 getIni 取） */
    @Volatile
    var parsed: ParsedIni? = null
)

/** 检查器定义：id 全局唯一，title/description 供设置页展示 */
interface SemanticChecker {
    val id: String
    val title: String
    val description: String
    /** 默认开启（用户可在设置里单独关闭） */
    val defaultOn: Boolean
    fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue>
}

/** 构造检查结果的便捷工厂（与 TS 的 issue() 同名同参） */
fun issue(
    line: Int,
    message: String,
    suggestion: String,
    ruleId: String,
    severity: SemanticSeverity = SemanticSeverity.ERROR,
    evidence: String? = null
): SemanticIssue = SemanticIssue(
    line = line,
    message = message,
    severity = severity,
    suggestion = suggestion,
    ruleId = ruleId,
    evidence = evidence
)
