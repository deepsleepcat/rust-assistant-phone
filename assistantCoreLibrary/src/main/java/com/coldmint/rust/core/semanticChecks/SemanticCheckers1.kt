package com.coldmint.rust.core.semanticChecks

/**
 * 语义检查器 1/2（移植自手机工程 semanticChecks 前 8 条规则）：
 * 文件级 / 键名拼写 / core 数值 / 移动与转向速度 / 弹体生命周期与射程 / 挂载点。
 */

/** 这些节出现即视为单位文件 */
private val UNIT_SECTIONS = setOf("core", "graphics", "movement", "attack", "turret_", "projectile_")

/** 文件级检查：单位文件必须有 [core] 节和 name 键；name 不允许空白字符。
 * .template 是模板源文件（引擎只加载 .ini），不要求 [core]/name。 */
object CheckFile : SemanticChecker {
    override val id = "checkFile"
    override val title = "文件级检查"
    override val description = "单位文件必须有 [core] + name，name 不允许空白字符"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        // .template 模板源文件不要求 [core]/name（引擎不加载 .template 为单位）
        if (ctx?.file != null && Regex("""\.template$""", RegexOption.IGNORE_CASE).containsMatchIn(ctx.file)) return issues
        val ini = getIni(ctx, content)
        if (ini.sections.isEmpty()) return issues // 空文件/纯注释：不打扰

        val isUnitFile = ini.sections.any { s ->
            val lower = sectionEnName(s, ctx)
            UNIT_SECTIONS.contains(lower) || UNIT_SECTIONS.any { p -> p.endsWith("_") && lower.startsWith(p) }
        }
        if (!isUnitFile) return issues

        val core = ini.sections.firstOrNull { sectionEnName(it, ctx) == "core" }
        if (core == null) {
            issues.add(
                issue(
                    ini.sections[0].startLine,
                    "缺少 [core] 节，游戏不会把该文件加载为单位",
                    "在文件开头添加 [core] 节并声明 name（如 [core]\nname: myUnit）",
                    id, SemanticSeverity.ERROR, "[${ini.sections[0].name}]"
                )
            )
            return issues
        }
        val name = keyValuesInSection(core).firstOrNull { toEnKey(it.key, ctx?.keyZhToEn ?: ctx?.zhToEn).lowercase() == "name" }
        when {
            name == null -> issues.add(
                issue(
                    core.startLine,
                    "[core] 节缺少 name 键，单位无法注册",
                    "在 [core] 节添加 name: <单位唯一标识>（如 name: myTank）",
                    id, SemanticSeverity.ERROR, "[${core.name}]"
                )
            )
            name.value.isBlank() -> issues.add(
                issue(
                    name.line,
                    "单位 name 为空，单位无法注册",
                    "填写单位唯一标识（如 name: myTank）",
                    id, SemanticSeverity.ERROR, name.value
                )
            )
            Regex("""\s""").containsMatchIn(name.value) -> issues.add(
                issue(
                    name.line,
                    "单位 name「${name.value}」包含空白字符",
                    "name 是内部唯一标识，用无空格的小驼峰命名（如 myTank）；显示名用 displayLocaleKey/description",
                    id, SemanticSeverity.WARNING, name.value
                )
            )
        }
        return issues
    }
}

/** 宏字段段（action_1_convertTo / builtFrom_1_name / resourceAmount_2 等）与
 * 动画时间键（body_0s / arm1_0s / leg3_1s）与 mutator 变体：跳过拼写检查 */
private fun looksLikeMacroField(key: String): Boolean =
    Regex("""_\d+_""").containsMatchIn(key) ||
        Regex("""^[a-zA-Z]+_\d+$""").containsMatchIn(key) ||
        Regex("""_\d*\.?\d+s$""").containsMatchIn(key) ||
        key.startsWith("mutator")

/** 引擎指令/语言后缀键：@ 开头返回 null（跳过）；_en/_zh 等后缀剥出基础名 */
private fun engineDirectiveBase(key: String): String? {
    if (key.startsWith("@")) return null
    val m = Regex("""^(.*)_[a-z]{2}(?:_[a-z]{2})?$""", RegexOption.IGNORE_CASE).find(key)
    if (m != null && m.groupValues[1].isNotEmpty()) return m.groupValues[1]
    return key
}

/** Levenshtein 距离（≤ 2 视为相似；超过 2 提前返回 3 避免无谓计算） */
internal fun levenshtein(a: String, b: String, max: Int = 2): Int {
    if (a == b) return 0
    if (Math.abs(a.length - b.length) > max) return max + 1
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    val dp = IntArray(b.length + 1) { j -> j }
    for (i in 1..a.length) {
        var prev = dp[0]
        dp[0] = i
        for (j in 1..b.length) {
            val tmp = dp[j]
            dp[j] = minOf(
                dp[j] + 1,
                dp[j - 1] + 1,
                prev + if (a[i - 1] == b[j - 1]) 0 else 1
            )
            prev = tmp
        }
    }
    return dp[b.length]
}

/** 找相似候选：首字符相同 + 长度差 ≤ 2 + 编辑距离 ≤ 2（返回最相似者） */
fun findSimilarKey(unknown: String, allKeys: List<String>): String? {
    val lower = unknown.lowercase()
    val first = lower.firstOrNull() ?: return null
    var bestKey: String? = null
    var bestDist = Int.MAX_VALUE
    for (k in allKeys) {
        val kl = k.lowercase()
        if (kl == lower) return k
        if (kl.firstOrNull() != first) continue
        if (Math.abs(kl.length - lower.length) > 2) continue
        val dist = levenshtein(lower, kl)
        if (dist <= 2 && dist < bestDist) {
            bestKey = k
            bestDist = dist
        }
    }
    return bestKey
}

/** 键名拼写检查：键不在代码表时与代码表键比对相似度，疑似拼写错误给出候选键名 */
object CheckKeyTypos : SemanticChecker {
    override val id = "checkKeyTypos"
    override val title = "键名拼写检查"
    override val description = "键不在代码表时，与代码表键比对相似度，疑似拼写错误给出候选键名"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val allKeys = ctx?.codes ?: return issues
        val findCode = ctx.findCode ?: return issues
        val keyValues = getIni(ctx, content).keyValues
        val seen = mutableSetOf<String>()
        for (kv in keyValues) {
            val enKey = toEnKey(kv.key, ctx.keyZhToEn ?: ctx.zhToEn)
            if (seen.contains(enKey)) continue
            seen.add(enKey)
            if (findCode(enKey) != null) continue // 代码表命中（含中文回译命中）
            // 键原文是词典已知译名（如 mod-info 的自定义中文键「作者」「地图」）→
            // 用户写的是合法中文词，不做英文拼写建议
            if (ctx.zhToEn?.invoke(kv.key) != null) continue
            if (looksLikeMacroField(enKey)) continue
            val base = engineDirectiveBase(enKey)
            if (base == null) continue // @ 引擎指令
            // 语言后缀键（displayText_en）：基础名在代码表 = 合法；否则基础名照常查拼写
            val checkKey = if (base != enKey) base else enKey
            if (checkKey != enKey && findCode(checkKey) != null) continue
            val similar = findSimilarKey(checkKey, allKeys)
            // 含 # 的候选是占位符（canbuild_#_name 等），不是可写的键名，不做建议
            if (similar != null && !similar.contains("#")) {
                issues.add(
                    issue(
                        kv.line,
                        "「${kv.key}」不在代码表中，疑似拼写错误",
                        "是否应为「$similar」？确认后修改键名",
                        id, SemanticSeverity.WARNING, kv.key
                    )
                )
            }
        }
        return issues
    }
}

/** 必须 ≥ 0 的 core 键（0 合法但提示；负数报错） */
private val MUST_POSITIVE = setOf("maxhp", "mass", "radius")
private val MUST_NON_NEGATIVE = setOf("price")

/** price 多资源段是否合法（纯数字 或 资源名[=:]数字；引擎 resource 语法同时认 = 和 :） */
private fun isPriceSegment(seg: String): Boolean =
    Regex("""^-?\d+(?:\.\d+)?$""").containsMatchIn(seg) ||
        Regex("""^[^=:,]+[=:]-?\d+(?:\.\d+)?$""").containsMatchIn(seg)

/** 价格段的数值部分是否为负 */
private fun priceSegmentNegative(seg: String): Boolean {
    val m = Regex("""-?\d+(?:\.\d+)?$""").find(seg.trim()) ?: return false
    return m.value.toDouble() < 0
}

/** core 数值为正：maxHp/mass/radius 必须为正数，price 必须 ≥ 0（免费单位允许 0） */
object CheckPositiveCoreStats : SemanticChecker {
    override val id = "checkPositiveCoreStats"
    override val title = "core 数值为正"
    override val description = "maxHp/mass/radius 必须为正数，price 必须 ≥ 0（免费单位允许 0）"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            if (sectionEnName(sec, ctx) != "core") continue
            for (kv in keyValuesInSection(sec)) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                if (MUST_POSITIVE.contains(key)) {
                    val n = toNumber(kv.value)
                    when {
                        n == null -> issues.add(
                            issue(kv.line, "「${kv.key}」的值「${kv.value}」不是数字", "改成数字（如 maxHp: 500）", id, SemanticSeverity.ERROR, kv.value)
                        )
                        n < 0 -> issues.add(
                            issue(kv.line, "「${kv.key}」不能为负数，当前为 ${n.toInt()}", "改成 ≥ 0 的数值", id, SemanticSeverity.ERROR, kv.value)
                        )
                        n == 0.0 -> issues.add(
                            issue(kv.line, "「${kv.key}」为 0（单位会立即死亡/不可选中）", "改成大于 0 的数值；判定/模板单位可保持 0", id, SemanticSeverity.WARNING, kv.value)
                        )
                    }
                } else if (MUST_NON_NEGATIVE.contains(key)) {
                    // 价格：引擎资源解析器按逗号或竖线分段，段 = 纯数字 或 资源名[=:]数字
                    //（同时认 = 和 :，如 price: 20,矿=500）。负数段游戏拒绝，报 error。
                    val segments = kv.value.split(Regex("""[,|]""")).map { it.trim() }.filter { it.isNotEmpty() }
                    if (Regex("""[,|]""").containsMatchIn(kv.value)) {
                        when {
                            segments.isEmpty() || !segments.all { isPriceSegment(it) } -> issues.add(
                                issue(kv.line, "「${kv.key}」的值「${kv.value}」不是合法价格", "用数字（如 price: 500）或资源价格（如 price: 20,矿=500）", id, SemanticSeverity.ERROR, kv.value)
                            )
                            segments.any { priceSegmentNegative(it) } -> issues.add(
                                issue(kv.line, "「${kv.key}」包含负价格，游戏会拒绝", "改成 ≥ 0 的数值（免费单位用 0）", id, SemanticSeverity.ERROR, kv.value)
                            )
                        }
                        continue
                    }
                    if (isPriceSegment(kv.value)) {
                        // 单段资源价格（price: 矿=500）：格式合法，只查负数
                        if (priceSegmentNegative(kv.value)) {
                            issues.add(
                                issue(kv.line, "「${kv.key}」不能为负数", "改成 ≥ 0 的数值（免费单位用 0）", id, SemanticSeverity.ERROR, kv.value)
                            )
                        }
                        continue
                    }
                    val n = toNumber(kv.value)
                    when {
                        n == null -> issues.add(
                            issue(kv.line, "「${kv.key}」的值「${kv.value}」不是数字", "改成数字（如 price: 500）或资源价格（如 price: 20,矿=500）", id, SemanticSeverity.ERROR, kv.value)
                        )
                        n < 0 -> issues.add(
                            issue(kv.line, "「${kv.key}」不能为负数，当前为 ${n.toInt()}", "改成 ≥ 0 的数值（免费单位用 0）", id, SemanticSeverity.ERROR, kv.value)
                        )
                    }
                }
            }
        }
        return issues
    }
}

private val SPEED_KEYS = setOf("movespeed", "moveaccelerationspeed", "movedecelerationspeed")

/** 移动速度为正：[movement] 节 moveSpeed 必须 > 0（只有负数报错；0 是合法语义），
 * moveAccelerationSpeed / moveDecelerationSpeed 必须 ≥ 0 */
object CheckPositiveMovementSpeed : SemanticChecker {
    override val id = "checkPositiveMovementSpeed"
    override val title = "移动速度为正"
    override val description = "[movement] 节 moveSpeed 必须 > 0，加/减速度必须 ≥ 0"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            if (sectionEnName(sec, ctx) != "movement") continue
            for (kv in keyValuesInSection(sec)) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                if (!SPEED_KEYS.contains(key)) continue
                val n = toNumber(kv.value)
                when {
                    n == null -> issues.add(
                        issue(kv.line, "「${kv.key}」的值「${kv.value}」不是数字", "改成数字（如 moveSpeed: 1.0）", id, SemanticSeverity.ERROR, kv.value)
                    )
                    n < 0 -> issues.add(
                        issue(kv.line, "「${kv.key}」不能为负数，当前为 ${n.toInt()}", "改成 ≥ 0 的数值", id, SemanticSeverity.ERROR, kv.value)
                    )
                }
            }
        }
        return issues
    }
}

/** 转向速度为正：[movement] maxTurnSpeed 与 [attack] turretTurnSpeed 必须 ≥ 0
 *（0 是官方合法语义——固定炮塔/不转向形态） */
object CheckPositiveRotateTurnSpeed : SemanticChecker {
    override val id = "checkPositiveRotateTurnSpeed"
    override val title = "转向速度为正"
    override val description = "[movement] maxTurnSpeed 与 [attack] turretTurnSpeed 必须 ≥ 0"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            val lower = sectionEnName(sec, ctx)
            if (lower != "movement" && lower != "attack") continue
            val keyName = if (lower == "movement") "maxturnspeed" else "turretturnspeed"
            for (kv in keyValuesInSection(sec)) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                if (key != keyName) continue
                val n = toNumber(kv.value)
                when {
                    n == null -> issues.add(
                        issue(kv.line, "「${kv.key}」的值「${kv.value}」不是数字", "改成数字（如 maxTurnSpeed: 1.0）", id, SemanticSeverity.ERROR, kv.value)
                    )
                    n < 0 -> issues.add(
                        issue(kv.line, "「${kv.key}」不能为负数，当前为 ${n.toInt()}", "改成 ≥ 0 的数值", id, SemanticSeverity.ERROR, kv.value)
                    )
                }
            }
        }
        return issues
    }
}

/** 游戏内置弹体名（官方单位直接引用的常见内置弹体，白名单放行） */
internal val BUILTIN_PROJECTILES = setOf(
    "1", "2", "3",
    "torpedo", "laserShot", "antiNukeMissile", "plasma", "main", "antiNukeProjectile",
    "smallLaser", "scoutBotProjectile", "nukeProjectile", "lightning", "laser",
    "gunShot", "flak", "beam", "explode", "bomb", "missile", "bullet", "cannon", "rocket"
)

/** 可能引用弹体的键（key 小写） */
private val PROJECTILE_REF_KEYS = setOf(
    "projectile", "projectiles", "spawnprojectile", "spawnprojectiles", "createprojectile"
)

/** 弹体生命周期：被引用的 [projectile_xxx] 节必须有 life 且 ≥ 0；
 * 引用的弹体（非内置）必须能在本文件/项目内找到定义 */
object CheckProjectileLifecycle : SemanticChecker {
    override val id = "checkProjectileLifecycle"
    override val title = "弹体生命周期"
    override val description = "[projectile_N] 必须有 life > 0；引用的弹体（非内置）必须存在定义"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val ini = getIni(ctx, content)
        val zhToEn = ctx?.zhToEn

        // 本文件内已定义的弹体名（[projectile_xxx] 节名去前缀，小写）
        val definedProjectiles = mutableSetOf<String>()
        for (sec in ini.sections) {
            val lower = sectionEnName(sec, ctx)
            if (lower.startsWith("projectile_")) {
                definedProjectiles.add(lower.substring("projectile_".length))
            }
        }

        // 1) 弹体节必须有 life（仅当该弹体被引用时——特效/自爆弹体官方不带 life）
        val referenced = mutableSetOf<String>()
        for (kv in ini.keyValues) {
            val key = toEnKey(kv.key, zhToEn).lowercase()
            if (!PROJECTILE_REF_KEYS.contains(key)) continue
            for (raw in kv.value.split(',')) {
                val ref = raw.trim().replace(Regex("""^CUSTOM:"""), "").lowercase()
                if (ref.isNotEmpty() && ref != "none" && !Regex("""^\d+$""").containsMatchIn(ref) && !BUILTIN_PROJECTILES.contains(ref)) {
                    referenced.add(ref)
                }
            }
        }
        for (sec in ini.sections) {
            val lower = sectionEnName(sec, ctx)
            if (!lower.startsWith("projectile_")) continue
            val name = lower.substring("projectile_".length)
            val kvs = keyValuesInSection(sec)
            val life = kvs.firstOrNull { toEnKey(it.key, zhToEn).lowercase() == "life" }
            if (life == null) {
                // 未被引用的弹体节：可能是特效弹体（官方 fabricator 的 projectile_explode），放行
                if (!referenced.contains(name)) continue
                issues.add(
                    issue(
                        sec.startLine,
                        "弹体节 [${sec.name}] 缺少 life（生命周期）",
                        "在节内添加 life: <帧数>（如 life: 60），否则弹体会在命中前消失或永不消失",
                        id, SemanticSeverity.ERROR, "[${sec.name}]"
                    )
                )
            } else {
                // life 是时间类型（引擎 time 读取：支持 s 后缀，如 life: 0.2s）
                val n = toTimeNumber(life.value)
                when {
                    n == null -> issues.add(
                        issue(life.line, "「life」的值「${life.value}」不是数字", "改成数字（如 life: 60）或带 s 后缀（如 life: 0.2s）", id, SemanticSeverity.ERROR, life.value)
                    )
                    n < 0 -> issues.add(
                        issue(life.line, "弹体 life 不能为负数，当前为 ${n.toInt()}", "改成 ≥ 0 的数值（0 表示即时生效）", id, SemanticSeverity.ERROR, life.value)
                    )
                }
            }
        }

        // 2) 引用检查：引用名非内置 → 本文件须有对应弹体节
        for (kv in ini.keyValues) {
            val key = toEnKey(kv.key, zhToEn).lowercase()
            if (!PROJECTILE_REF_KEYS.contains(key)) continue
            for (raw in kv.value.split(',')) {
                val display = raw.trim().replace(Regex("""^CUSTOM:"""), "")
                val ref = display.lowercase()
                if (ref.isEmpty() || ref == "none") continue
                if (Regex("""^\d+$""").containsMatchIn(ref) || BUILTIN_PROJECTILES.contains(ref)) continue
                if (definedProjectiles.contains(ref) || ctx?.projectProjectiles?.contains(ref) == true) continue
                issues.add(
                    issue(
                        kv.line,
                        "引用的弹体「$display」未在本文件定义（无 [projectile_$display] 节）",
                        "添加 [projectile_$display] 节定义；若为游戏内置或共享弹体可忽略此提示",
                        id, SemanticSeverity.WARNING, kv.value
                    )
                )
            }
        }
        return issues
    }
}

/** 弹体射程语义：弹体 speed 必须 ≥ 0（负数弹体会反向飞行）、directDamage ≥ 0
 *（负伤害给目标回血）、range ≥ 0 */
object CheckProjectileRangeSemantics : SemanticChecker {
    override val id = "checkProjectileRangeSemantics"
    override val title = "弹体射程语义"
    override val description = "弹体 speed 必须 > 0，directDamage ≥ 0，range > 0"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            if (!sectionEnName(sec, ctx).startsWith("projectile_")) continue
            for (kv in keyValuesInSection(sec)) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                val n = toNumber(kv.value)
                if (key == "speed" || key == "range") {
                    when {
                        n == null -> issues.add(
                            issue(kv.line, "「${kv.key}」的值「${kv.value}」不是数字", "改成数字（如 $key: 3.0）", id, SemanticSeverity.ERROR, kv.value)
                        )
                        n < 0 -> issues.add(
                            issue(
                                kv.line,
                                "弹体「$key」不能为负数，当前为 ${n.toInt()}",
                                if (key == "speed") "速度为负的弹体会反向飞行，改成 ≥ 0" else "射程为负的弹体打不到目标，改成 ≥ 0",
                                id, SemanticSeverity.ERROR, kv.value
                            )
                        )
                    }
                } else if (key == "directdamage") {
                    when {
                        n != null && n < 0 -> issues.add(
                            issue(kv.line, "弹体 directDamage 不能为负数，当前为 ${n.toInt()}", "改成 ≥ 0 的数值（负伤害会给目标回血）", id, SemanticSeverity.ERROR, kv.value)
                        )
                        n == null -> issues.add(
                            issue(kv.line, "「${kv.key}」的值「${kv.value}」不是数字", "改成数字（如 directDamage: 20）", id, SemanticSeverity.ERROR, kv.value)
                        )
                    }
                }
            }
        }
        return issues
    }
}

private val POSITION_KEYS = setOf("x", "y")

/** 挂载点位置：[attachment_xxx] 与 [turret_N] 的 x/y 必须是数字（像素坐标） */
object CheckAttachmentPosition : SemanticChecker {
    override val id = "checkAttachmentPosition"
    override val title = "挂载点位置"
    override val description = "[attachment_xxx] 与 [turret_N] 的 x/y 坐标必须是数字"
    override val defaultOn = true

    override fun check(content: String, ctx: SemanticCheckContext?): List<SemanticIssue> {
        val issues = mutableListOf<SemanticIssue>()
        val zhToEn = ctx?.zhToEn
        for (sec in getIni(ctx, content).sections) {
            val lower = sectionEnName(sec, ctx)
            if (!lower.startsWith("attachment") && !lower.startsWith("turret_")) continue
            for (kv in keyValuesInSection(sec)) {
                val key = toEnKey(kv.key, zhToEn).lowercase()
                if (!POSITION_KEYS.contains(key)) continue
                if (toNumber(kv.value) == null) {
                    issues.add(
                        issue(
                            kv.line,
                            "「${kv.key}」的值「${kv.value}」不是数字（坐标为像素数值）",
                            "改成数字（如 $key: 0 或 $key: -12.5）",
                            id, SemanticSeverity.ERROR, kv.value
                        )
                    )
                }
            }
        }
        return issues
    }
}
