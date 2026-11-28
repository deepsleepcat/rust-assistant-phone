package com.coldmint.rust.core.semanticChecks

/**
 * 语义检查器 2/2（移植自手机工程 semanticChecks 后 8 条规则）：
 * 绘制层 / 阴影偏移 / 逻辑布尔 / 动画时序 / 资源路径 / 危险引用 / action 引用 / 版本兼容。
 */

/** 官方 1.15 绘制层枚举（value_type.json drawLayer.list；引擎 jar 的识别表与
 * 社区 wiki 一致，均为 8 个值，无 water——water 是 movementType 的值不是绘制层） */
val DRAW_LAYERS = setOf(
    "wreaks", "underwater", "bottom", "ground", "ground2", "experimentals", "air", "top"
)

/** 绘制层枚举合法性：[graphics] drawLayer 必须是游戏支持的绘制层枚举 */
object CheckDrawLayerEnum : SemanticChecker {
    override val id = "checkDrawLayerEnum"
    override val title = "绘制层枚举合法性"
    override val description = "[graphics] drawLayer 必须是合法绘制层（ground/air/…）"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            if (sectionEnName(sec, ctx) != "graphics") continue
            for (kv in keyValuesInSection(sec)) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                if (key != "drawlayer") continue
                if (!isEnumValue(kv.value, DRAW_LAYERS)) {
                    issues.add(
                        issue(
                            kv.line,
                            "drawLayer 值「${kv.value}」不是合法绘制层",
                            "使用其中之一：${DRAW_LAYERS.joinToString(" / ")}",
                            id, SemanticSeverity.ERROR, kv.value
                        )
                    )
                }
            }
        }
        return issues
    }
}

private val SHADOW_OFFSET_KEYS = setOf("shadowoffsetx", "shadowoffsety")

/** 阴影偏移：[graphics] shadowOffsetX/Y 必须是数字，且两个偏移键成对出现 */
object CheckGraphicsShadowOffset : SemanticChecker {
    override val id = "checkGraphicsShadowOffset"
    override val title = "阴影偏移"
    override val description = "[graphics] shadowOffsetX/Y 必须是数字，且两个偏移键成对出现"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            if (sectionEnName(sec, ctx) != "graphics") continue
            val kvs = keyValuesInSection(sec)
            val hasX = kvs.any { toEnKey(it.key, zhToEn).lowercase() == "shadowoffsetx" }
            val hasY = kvs.any { toEnKey(it.key, zhToEn).lowercase() == "shadowoffsety" }
            if (hasX != hasY) {
                issues.add(
                    issue(
                        sec.startLine,
                        "阴影偏移只写了 ${if (hasX) "shadowOffsetX" else "shadowOffsetY"}，建议成对补齐",
                        "补齐另一个偏移键（游戏默认按单位中心偏移，单写一个会导致阴影位置不对称）",
                        id, SemanticSeverity.INFO, if (hasX) "shadowOffsetX" else "shadowOffsetY"
                    )
                )
            }
            for (kv in kvs) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                if (!SHADOW_OFFSET_KEYS.contains(key)) continue
                if (toNumber(kv.value) == null) {
                    issues.add(
                        issue(kv.line, "「${kv.key}」的值「${kv.value}」不是数字", "改成数字（如 shadowOffsetX: 1）", id, SemanticSeverity.ERROR, kv.value)
                    )
                }
            }
        }
        return issues
    }
}

/** 已知的逻辑布尔字段（代码表 type 含 logicboolean / boolean） */
private fun isLogicBooleanField(ctx: SemanticCheckContext?, enKey: String): Boolean {
    val code = ctx?.findCode?.invoke(enKey) ?: return false
    return code.type.split(',').any { t ->
        val v = t.trim().lowercase()
        v == "logicboolean" || v == "boolean"
    }
}

/** 括号计数（铁锈逻辑表达式无字符串字面量，无需特殊处理） */
private fun bracketDelta(value: String): Int {
    var delta = 0
    for (ch in value) {
        if (ch == '(') delta++
        else if (ch == ')') delta--
    }
    return delta
}

/** 剥离最外层 if(...) 括号（若有）：括号内再混用 and/or 才算歧义 */
private fun stripOuterParens(value: String): String {
    val trimmed = value.trim()
    val m = Regex("""^(?:if|如果)?\s*\((.*)\)\s*$""", RegexOption.IGNORE_CASE).find(trimmed)
    if (m != null) return m.groupValues[1]
    return trimmed
}

/** 逻辑布尔表达式优先级：括号必须配对；and/or 混用建议加括号明确优先级 */
object CheckLogicBooleanPrecedence : SemanticChecker {
    override val id = "checkLogicBooleanPrecedence"
    override val title = "逻辑布尔表达式优先级"
    override val description = "逻辑表达式括号必须配对；and/or 混用建议加括号明确优先级"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val findCode = ctx?.findCode ?: return issues
        val zhToEn = ctx.zhToEn
        for (sec in getIni(ctx, content).sections) {
            for (kv in keyValuesInSection(sec)) {
                val enKey = toEnKey(kv.key, zhToEn)
                if (!isLogicBooleanField(ctx, enKey)) continue
                val value = kv.value
                if (value.isEmpty()) continue
                if (value.contains("\${")) continue // 变量表达式，不检查
                val delta = bracketDelta(value)
                if (delta != 0) {
                    issues.add(
                        issue(
                            kv.line,
                            "逻辑表达式括号不配对（${if (delta > 0) "多 $delta 个左括号" else "多 ${-delta} 个右括号"}），可能导致优先级错误",
                            "补齐括号（如 if( a and (b or c) )）",
                            id, SemanticSeverity.ERROR, value
                        )
                    )
                } else {
                    val inner = stripOuterParens(value)
                    if (inner.contains(" and ") && inner.contains(" or ") && !inner.contains("(")) {
                        issues.add(
                            issue(
                                kv.line,
                                "逻辑表达式同时使用 and 与 or 且没有括号，优先级可能不符合预期",
                                "用括号明确优先级（如 if( a and (b or c) )）",
                                id, SemanticSeverity.WARNING, value
                            )
                        )
                    }
                }
            }
        }
        return issues
    }
}

/** 动画时间键：前缀（字母/数字）+ 时间（可负、可小数）+ s；如 body_0.8s / leg3_1s */
private val ANIM_TIME_KEY_RE = Regex("""^[a-z][a-z0-9]*_(?:-?\d+(?:\.\d+)?)s$""", RegexOption.IGNORE_CASE)

/** 事件时序语义：动画节时间键必须为非负数且按前缀分组单调递增 */
object CheckEventTimingSemantics : SemanticChecker {
    override val id = "checkEventTimingSemantics"
    override val title = "事件时序语义"
    override val description = "动画节时间键（body_Ns / armN_Ns 等）必须为非负数且节内单调递增"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        for (sec in getIni(ctx, content).sections) {
            if (!sectionEnName(sec, ctx).startsWith("animation")) continue
            // 官方动画键交错排列（leg1_0.5s、leg2_0.5s、leg1_3s…），
            // 每个前缀（leg1/leg2/body…）是独立时间轴，单调性按前缀分组跟踪
            val lastByPrefix = mutableMapOf<String, Double>()
            for (kv in keyValuesInSection(sec)) {
                if (!ANIM_TIME_KEY_RE.containsMatchIn(kv.key)) continue
                // 前缀 = 键去掉「_时间s」部分（如 leg1_0.5s → leg1）
                val timeText = kv.key.dropLast(1).replace(Regex("""^[a-z][a-z0-9]*_""", RegexOption.IGNORE_CASE), "")
                val prefix = kv.key.dropLast(timeText.length + 2)
                val t = timeText.toDoubleOrNull()
                if (t == null || !t.isFinite() || t < 0) {
                    issues.add(
                        issue(
                            kv.line,
                            "动画时间键「${kv.key}」不是有效的非负时间",
                            "用 秒 为单位（如 body_0.5s: {frame:1}）",
                            id, SemanticSeverity.ERROR, kv.key
                        )
                    )
                    continue
                }
                val lastTime = lastByPrefix[prefix]
                if (lastTime != null && t < lastTime) {
                    issues.add(
                        issue(
                            kv.line,
                            "动画时间 ${t}s 小于该轴上一关键帧 $lastTime s（$prefix），动画会跳帧",
                            "按时间顺序排列关键帧（如 0s → 0.5s → 1s）",
                            id, SemanticSeverity.WARNING, kv.key
                        )
                    )
                }
                lastByPrefix[prefix] = t
            }
        }
        return issues
    }
}

/** 资源路径类键（小写） */
private val RESOURCE_KEYS = setOf(
    "image", "image_wreak", "image_turret", "image_shadow", "image_foot_shadow",
    "image_end_shadow", "iconimage", "beamimage", "beamimageend", "beamimagestart"
)

/** 资源/HUD 语义：图片等资源路径不允许前导斜杠与 .. 越界引用 */
object CheckResourceHudSemantics : SemanticChecker {
    override val id = "checkResourceHudSemantics"
    override val title = "资源/HUD 语义"
    override val description = "图片等资源路径不允许前导斜杠与 .. 越界引用"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            if (sectionEnName(sec, ctx) != "graphics") continue
            for (kv in keyValuesInSection(sec)) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                if (!RESOURCE_KEYS.contains(key)) continue
                val value = kv.value
                if (value.isEmpty() || value == "NONE" || value == "AUTO" || value == "SHARED" || value.startsWith("SHARED:")) continue
                if (value.startsWith("/") || value.startsWith("\\")) {
                    issues.add(
                        issue(
                            kv.line,
                            "「${kv.key}」以斜杠开头（$value），游戏按单位目录相对路径加载会找不到文件",
                            "去掉开头的斜杠，写成相对路径（如 image: base3.png）",
                            id, SemanticSeverity.WARNING, value
                        )
                    )
                }
                if (Regex("""(^|/|\\|:)\.\.($|/|\\)""").containsMatchIn(value)) {
                    issues.add(
                        issue(
                            kv.line,
                            "「${kv.key}」包含 .. 路径穿越（$value），打包后引用会失效",
                            "把资源复制到单位目录内，用相对路径引用",
                            id, SemanticSeverity.ERROR, value
                        )
                    )
                }
            }
        }
        return issues
    }
}

/** 引用单位的键（小写；宏字段 builtFrom_N_name 单独匹配） */
private val UNIT_REF_KEYS = setOf("convertto", "spawnunit", "spawnunits")
/** 游戏特殊值：不检查存在性 */
private val SPECIAL_VALUES = setOf("none", "ignore", "auto", "this", "self")

/** 危险单位引用：builtFrom/convertTo 等引用的单位必须存在（项目内或游戏内置） */
object CheckRiskyUnitReferenceSemantics : SemanticChecker {
    override val id = "checkRiskyUnitReferenceSemantics"
    override val title = "危险单位引用"
    override val description = "builtFrom/convertTo 等引用的单位必须存在（项目内或游戏内置），否则静默失效"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val unitNames = ctx?.unitNames ?: return issues // 无项目数据：跳过引用检查
        val known = lowerUnitNames(unitNames)
        val ini = getIni(ctx, content)
        val zhToEn = ctx.zhToEn
        for (kv in ini.keyValues) {
            val enKey = toEnKey(kv.key, zhToEn)
            val lower = enKey.lowercase()
            val isBuiltFrom = Regex("""^builtfrom_\d+_name$""").containsMatchIn(lower)
            if (!isBuiltFrom && !UNIT_REF_KEYS.contains(lower)) continue
            // action 节内的 convertTo 由 checkActionReferences 检查，这里跳过避免重复报
            if (lower == "convertto") {
                val inAction = ini.sections.any { s ->
                    kv.line >= s.startLine && kv.line < s.endLine &&
                        (sectionEnName(s, ctx).startsWith("action_") || sectionEnName(s, ctx).startsWith("hiddenaction_"))
                }
                if (inAction) continue
            }
            // 值支持引擎单位列表语法（spawnUnits: 单位名*数量(参数=值,...)），剥语法后逐个匹配
            for (ref in parseUnitListValue(kv.value)) {
                val lref = ref.lowercase()
                if (SPECIAL_VALUES.contains(lref) || lref.startsWith("custom:")) continue
                if (known.contains(lref) || BUILTIN_UNITS.contains(lref)) continue
                issues.add(
                    issue(
                        kv.line,
                        "引用的单位「$ref」不在当前项目里",
                        "确认单位名拼写；若引用其他模组/游戏内置单位，打包到游戏后需保证该单位存在",
                        id, SemanticSeverity.WARNING, ref
                    )
                )
            }
        }
        return issues
    }
}

/** 节名是否行动节（引擎 ag.java：前缀 action_ / hiddenAction_ 精确 startsWith） */
private fun isActionSection(lower: String): Boolean =
    lower.startsWith("action_") || lower.startsWith("hiddenaction_")

/** action 引用完整性：convertTo 引用必须存在；疑似行动节名缺 _ 前缀要提示 */
object CheckActionReferences : SemanticChecker {
    override val id = "checkActionReferences"
    override val title = "action 引用完整性"
    override val description = "action 的 convertTo 引用必须存在；action 节名必须合法"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val ini = getIni(ctx, content)
        val zhToEn = ctx?.zhToEn
        val unitNames = ctx?.unitNames

        // 1) 疑似行动节名（[action] / [hiddenAction]，缺 _ 前缀）：
        //    引擎里这不是行动节，节内键会全部成为未使用键——提示用户补 _ 前缀。空节不打扰。
        for (sec in ini.sections) {
            val lower = sectionEnName(sec, ctx)
            if (lower != "action" && lower != "hiddenaction") continue
            if (sec.kvs.isEmpty()) continue
            issues.add(
                issue(
                    sec.startLine,
                    "「[${sec.name}]」疑似行动节但缺少 _ 前缀（引擎不会把它当行动）",
                    "改名加下划线（如 [action_xxx]、[hiddenAction_xxx]），否则节内键不被引擎读取",
                    id, SemanticSeverity.WARNING, "[${sec.name}]"
                )
            )
        }

        // 2) convertTo 引用存在性（action 节内 + core 宏字段 action_N_convertTo）
        if (unitNames != null) {
            val known = lowerUnitNames(unitNames)
            for (kv in ini.keyValues) {
                val enKey = toEnKey(kv.key, zhToEn)
                val lower = enKey.lowercase()
                val isActionMacro = Regex("""^action_\d+_convertto$""").containsMatchIn(lower)
                val isPlainConvert =
                    lower == "convertto" && ini.sections.any { s ->
                        kv.line >= s.startLine && kv.line < s.endLine && isActionSection(sectionEnName(s, ctx))
                    }
                if (!isActionMacro && !isPlainConvert) continue
                for (ref in parseUnitListValue(kv.value)) {
                    val lref = ref.lowercase()
                    if (ref.isEmpty() || SPECIAL_VALUES.contains(lref) || lref.startsWith("custom:")) continue
                    if (!known.contains(lref) && !BUILTIN_UNITS.contains(lref)) {
                        issues.add(
                            issue(
                                kv.line,
                                "convertTo 引用的单位「$ref」不在当前项目里",
                                "确认单位名拼写；引用的目标单位必须存在（缺失时升级静默失败）",
                                id, SemanticSeverity.WARNING, ref
                            )
                        )
                    }
                }
            }
        }
        return issues
    }
}

/** 版本兼容提示：字段 addVersion 晚于目标版本 / removeVersion 已失效时给出警告 */
object CheckVersionCompatibility : SemanticChecker {
    override val id = "checkVersionCompatibility"
    override val title = "版本兼容提示"
    override val description = "写入的字段与当前项目目标游戏版本的兼容性（过新/已移除）"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val findCode = ctx?.findCode ?: return issues
        val target = ctx.targetVersionNumber ?: return issues // 版本数据缺失：跳过（不误报）
        val zhToEn = ctx.zhToEn
        val versionName = ctx.versionNumberToName
        val seen = mutableSetOf<String>()
        for (kv in getIni(ctx, content).keyValues) {
            val enKey = toEnKey(kv.key, zhToEn)
            val lower = enKey.lowercase()
            if (seen.contains(lower)) continue
            seen.add(lower)
            val code = findCode(enKey) ?: continue
            // 过新字段：加入版本 > 目标版本 → 旧游戏不识别
            if (code.addVersion != null && code.addVersion > target) {
                val added = versionName?.invoke(code.addVersion) ?: code.addVersion.toString()
                issues.add(
                    issue(
                        kv.line,
                        "「${kv.key}」在版本 $added 才加入，目标版本不认识该字段",
                        "把项目目标版本升级到 $added 及以上，或移除该字段",
                        id, SemanticSeverity.WARNING, kv.value
                    )
                )
            }
            // 已移除字段：removeVersion ≥ 0 且 ≤ 目标版本 → 字段已失效
            if (code.removeVersion != null && code.removeVersion >= 0 && code.removeVersion <= target) {
                val removed = versionName?.invoke(code.removeVersion) ?: code.removeVersion.toString()
                issues.add(
                    issue(
                        kv.line,
                        "「${kv.key}」在版本 $removed 已被移除/弃用",
                        "查找替代字段，或确认目标版本仍支持该字段",
                        id, SemanticSeverity.WARNING, kv.value
                    )
                )
            }
        }
        return issues
    }
}
