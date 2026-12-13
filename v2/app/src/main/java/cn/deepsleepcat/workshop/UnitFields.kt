package cn.deepsleepcat.workshop

/**
 * 单位（unit）配置常用字段词典，覆盖 [core]、[graphics]、[movement] 三个段。
 *
 * 字段名与段归属取自旧版 rust-assistant-phone 数据库 tables/code.json（section 为 core / graphics / movement）。
 * 中文标签与释义仅用于界面展示；写入文件的只有英文键名。
 * 不收录武器、核武与炮塔相关字段；示例值不确定时留空。
 *
 * - 段头（如 `[core]`）本身也是一个 [ModField]，其 key 含方括号。
 * - [insert] 只把字段插入它所属的段，不覆盖已有字段，其余内容（换行、注释、未知行）逐字保留。
 */
object UnitFields {

    private const val CORE = "[core]"
    private const val GRAPHICS = "[graphics]"
    private const val MOVEMENT = "[movement]"

    private class Entry(val section: String, val field: ModField)

    private fun e(section: String, key: String, label: String, help: String, example: String = ""): Entry =
        Entry(section, ModField(key, label, help, example))

    private val table: List<Entry> = listOf(
        // ---- [core] ----
        e(CORE, CORE, "核心", "单位核心属性段头，其下放置生命、护盾、维修等字段。", CORE),
        e(CORE, "name", "名称", "单位的原始名称，游戏用它区分其它单位。", "单位名称"),
        e(CORE, "maxHp", "生命值", "单位最大生命值，默认生成时即为此值。", "5000"),
        e(CORE, "mass", "质量", "单位质量，值越大，其它小质量单位推动它越困难。", "5000"),
        e(CORE, "price", "价格", "单位造价，可以为负数，负数时直接提供资金。"),
        e(CORE, "techLevel", "科技等级", "科技等级，共 3 级，影响界面颜色与早期建造。", "3"),
        e(CORE, "radius", "半径", "单位碰撞体积，也是实际可选择范围。"),
        e(CORE, "isBio", "是生物", "是否为生物，影响死亡声音与血迹。"),
        e(CORE, "displayText", "界面显示名称", "玩家看到的单位显示名称。"),
        e(CORE, "displayDescription", "界面显示描述", "玩家看到的单位描述。"),
        e(CORE, "altNames", "别名", "逗号分隔的备用名称，优先级低于 name。"),
        e(CORE, "stayNeutral", "保持中立", "为 false 时，中立单位靠近后不会变为玩家所属。"),
        e(CORE, "maxShield", "护盾值", "单位护盾最大值。"),
        e(CORE, "armour", "装甲", "单位装甲值。"),
        e(CORE, "armourMinDamageToKeep", "装甲最低伤害", "装甲作用后保留的最低伤害。"),
        e(CORE, "isBuilder", "是建造者", "单位是否能建造建筑。"),
        e(CORE, "isBuilding", "是建筑", "是否为建筑。"),
        e(CORE, "isBug", "是虫子", "是否为虫子类单位。"),
        e(CORE, "fogOfWarSightRange", "视野", "单位视野范围。"),
        e(CORE, "showOnMinimap", "显示在小地图上", "是否在小地图上显示该单位。"),
        e(CORE, "showOnMinimapToEnemies", "在迷你地图上显示给敌人", "是否在敌人的小地图上显示。"),
        e(CORE, "ignoreInUnitCapCalculation", "忽略单位上限计算", "为 true 时不计入单位数量上限。"),
        e(CORE, "nanoRange", "维修或建造范围", "维修或建造的有效距离。"),
        e(CORE, "nanoRepairSpeed", "维修速度", "修复速度，默认 0.2。"),
        e(CORE, "nanoBuildSpeed", "纳米建造速度", "建造速度，默认 1。"),
        e(CORE, "nanoFactorySpeed", "工厂速度乘数", "工厂生产时的建造速度乘数。"),
        e(CORE, "canRepairUnits", "可以修单位", "是否能修复其它单位，需要 isBuilder 为 true。"),
        e(CORE, "canRepairBuildings", "可以修建筑", "是否能修复建筑。"),
        e(CORE, "autoRepair", "可自动修", "是否自动修复附近受损单位。"),
        e(CORE, "maxTransportingUnits", "运输槽位数量", "可载入的单位格数。"),
        e(CORE, "transportSlotsNeeded", "运输占用位置", "被运输时占用的槽位数。"),
        e(CORE, "transportUnitsBlockAirAndWaterUnits", "禁止运输空军和海军", "为 true 时只能运输陆地单位。"),
        e(CORE, "canNotBeDamaged", "禁止受到伤害", "为 true 时单位不会受到伤害。"),
        e(CORE, "canNotBeGivenOrdersByPlayer", "禁止接受指令", "为 true 时单位不接受玩家或 AI 的指令。"),
        e(CORE, "createOnAggressiveTeam", "创建为敌对中立", "为 true 时此中立单位对所有玩家有敌意。"),
        e(CORE, "displayRadius", "单位选择时显示圆圈", "选中单位时显示的圆圈半径。"),

        // ---- [graphics] ----
        e(GRAPHICS, GRAPHICS, "图像", "单位图像段头，其下放置图像、动画与着色字段。", GRAPHICS),
        e(GRAPHICS, "image_offsetX", "图像X轴偏移", "图像在 X 轴上的偏移。"),
        e(GRAPHICS, "image_offsetY", "图像Y轴偏移", "图像在 Y 轴上的偏移。"),
        e(GRAPHICS, "teamColorsUseHue", "阵营色色相", "为 true 时整个单位使用队伍色。"),
        e(GRAPHICS, "image_back", "背景图像", "单位背景图像文件。"),
        e(GRAPHICS, "image", "主体图像", "单位主体图像文件名，格式为 png。"),
        e(GRAPHICS, "imageScale", "图像缩放比例", "调整图像大小，默认值为 1。", "1"),
        e(GRAPHICS, "image_wreak", "死亡图像", "单位死亡后的残骸图像。"),
        e(GRAPHICS, "scaleImagesTo", "缩放图像到", "将图像缩放到指定尺寸。"),
        e(GRAPHICS, "drawLayer", "绘制图层", "单位绘制所在层级，如 ground、ground2、air。", "ground"),
        e(GRAPHICS, "rotate_with_direction", "随角度旋转", "图像是否随移动方向旋转。"),
        e(GRAPHICS, "animation_direction_units", "多向动画度数", "每隔多少度切换一次素材，如 45 表示 8 个方向。", "45"),
        e(GRAPHICS, "animation_direction_strideX", "多向动画x向", "多向动画 X 方向步长。"),
        e(GRAPHICS, "animation_direction_strideY", "多向动画y向", "多向动画 Y 方向步长。"),
        e(GRAPHICS, "animation_direction_starting", "初始动画朝向", "第一帧所对应的朝向角度。"),
        e(GRAPHICS, "image_shield", "护盾图像", "护盾显示的图像。"),
        e(GRAPHICS, "teamColoringMode", "阵营色模式", "单位着色逻辑：disabled、hueShift、hueAdd、pureGreen。", "pureGreen"),
        e(GRAPHICS, "whenBeingBuiltMakeTransparentTill", "建造时透明度", "建造过程中的透明度。"),
        e(GRAPHICS, "icon_zoomed_out", "缩放图标", "缩放时显示的图标。"),
        e(GRAPHICS, "icon_zoomed_out_neverShow", "缩放图标永不显示", "为 true 时缩放图标永不显示。"),
        e(GRAPHICS, "showHealthBar", "显示生命条", "是否显示生命条，默认为 true。", "true"),
        e(GRAPHICS, "showEnergyBar", "显示能量条", "是否显示能量条，默认为 true。", "false"),
        e(GRAPHICS, "movementEffect", "运动效果", "自定义运动效果，可用内置或自定义效果。"),
        e(GRAPHICS, "movementEffectRate", "运动效果频率", "运动效果每隔多少帧产生一次。"),
        e(GRAPHICS, "repairEffect", "维修效果", "自定义维修效果，替换默认效果。"),
        e(GRAPHICS, "isVisibleToEnemies", "单位图像对敌人显示", "是否对敌人显示单位图像。"),
        e(GRAPHICS, "showSelectionIndicator", "显示选择指示器", "是否显示选择指示器。"),
        e(GRAPHICS, "default_frame", "默认帧", "默认显示的动画帧。"),

        // ---- [movement] ----
        e(MOVEMENT, MOVEMENT, "运动", "运动段头，其下放置移动、转向与高度字段。", MOVEMENT),
        e(MOVEMENT, "movementType", "移动类型", "单位可通行的地形类型，如 LAND、AIR、WATER、HOVER。", "LAND"),
        e(MOVEMENT, "slowDeathFall", "死亡缓慢降落", "死亡后是否缓慢降落。"),
        e(MOVEMENT, "moveSpeed", "移动速度", "单位的最大移动速度。", "1.2"),
        e(MOVEMENT, "moveAccelerationSpeed", "加速度", "加速到最大速度的加速度。"),
        e(MOVEMENT, "moveDecelerationSpeed", "减速度", "减速度，不要设得太小。"),
        e(MOVEMENT, "reverseSpeedPercentage", "倒车速度比率", "倒车速度相对前进速度的比例，默认 0.6。"),
        e(MOVEMENT, "maxTurnSpeed", "转弯速度", "最大转弯速度。"),
        e(MOVEMENT, "turnAcceleration", "转弯加速度", "转弯加速度。"),
        e(MOVEMENT, "moveSlidingMode", "移动后滑动", "移动后是否产生惯性滑动。"),
        e(MOVEMENT, "moveIgnoringBody", "移动忽略转向", "为 true 时无需先转弯即可移动。"),
        e(MOVEMENT, "moveSlidingDir", "移动滑动角度", "移动滑动的角度。"),
        e(MOVEMENT, "joinsGroupFormations", "加入队形", "是否加入编队。"),
        e(MOVEMENT, "startingHeightOffset", "创建时高度偏移", "创建时的高度偏移。"),
        e(MOVEMENT, "heightChangeRate", "高度变化率", "高度变化速率。"),
        e(MOVEMENT, "targetHeight", "到达高度", "飞行单位的目标高度。"),
        e(MOVEMENT, "targetHeightDrift", "高度浮动", "目标高度的浮动范围。"),
        e(MOVEMENT, "fallingAcceleration", "坠落加速", "坠落时的加速度。"),
        e(MOVEMENT, "fallingAccelerationDead", "死亡坠落加速", "死亡后坠落的加速度。"),
    )

    /** 全部条目：三个段头与各字段，顺序固定。 */
    val all: List<ModField> = table.map { it.field }

    /** 字段键（小写）到所属段头的映射，仅包含普通字段，不含段头自身。 */
    private val sectionByKey: Map<String, String> =
        table.filter { !isHeaderKey(it.field.key) }.associate { it.field.key.lowercase() to it.section }

    /**
     * 判断一行属于哪个字段。注释、空行、未知键返回 null；段头行（如 `[core]`）返回对应段头字段。
     */
    fun forLine(line: String): ModField? {
        val text = fold(line).trim()
        if (text.isEmpty() || isComment(text)) return null
        if (text.startsWith("[")) return headerField(text)
        val idx = separatorIndex(text)
        if (idx < 0) return null
        return fieldByKey(text.substring(0, idx))
    }

    /**
     * 模糊搜索，支持键名、中文标签与释义；按匹配度排序，空查询返回全部。
     */
    fun search(query: String): List<ModField> {
        val q = normalize(query)
        if (q.isEmpty()) return all
        return table
            .mapIndexed { index, entry -> Triple(score(q, entry.field), index, entry.field) }
            .filter { it.first > 0 }
            .sortedWith(compareByDescending<Triple<Int, Int, ModField>> { it.first }.thenBy { it.second })
            .map { it.third }
    }

    /**
     * 返回把 [field] 插入所属段后的全文。
     *
     * - 字段已存在于其所属段（忽略大小写，注释不计）时原样返回，不覆盖。
     * - 所属段缺失时，在文件末尾追加段头再写入字段。
     * - 段头字段（key 含方括号）只补齐段头，不写入任何键。
     * - 未知字段原样返回。
     */
    fun insert(text: String, field: ModField): String {
        val newline = if (text.contains("\r\n")) "\r\n" else "\n"
        if (isHeaderKey(field.key)) {
            val lines = splitLines(text)
            if (headerIndex(lines, field.key) != null) return text
            return appendBlock(text, newline, null, field.key)
        }
        val section = sectionOf(field) ?: return text
        if (contains(text, field)) return text

        val line = "${field.key}=${field.example}"
        val lines = splitLines(text)
        val header = headerIndex(lines, section) ?: return appendBlock(text, newline, line, section)

        val range = sectionRange(lines, header)
        val last = range.lastOrNull { content(lines[it]).isNotBlank() }
        val insertAt = if (last != null) last + 1 else range.first
        if (insertAt > 0 && !lines[insertAt - 1].endsWith("\n")) {
            lines[insertAt - 1] = lines[insertAt - 1] + newline
        }
        lines.add(insertAt, line + newline)
        return lines.joinToString("")
    }

    /**
     * 判断 [text] 的所属段内是否已有 [field]。段头字段判断段头是否存在。
     */
    fun contains(text: String, field: ModField): Boolean {
        val lines = splitLines(text)
        if (isHeaderKey(field.key)) return headerIndex(lines, field.key) != null
        val section = sectionOf(field) ?: return false
        val header = headerIndex(lines, section) ?: return false
        return sectionRange(lines, header).any { i ->
            val t = fold(content(lines[i])).trim()
            if (t.isEmpty() || isComment(t) || t.startsWith("[")) {
                false
            } else {
                val idx = separatorIndex(t)
                idx >= 0 && t.substring(0, idx).trim().equals(field.key, ignoreCase = true)
            }
        }
    }

    // ---- 内部实现 ----

    private fun isHeaderKey(key: String): Boolean = key.startsWith("[") && key.endsWith("]")

    private fun sectionOf(field: ModField): String? = sectionByKey[field.key.lowercase()]

    private fun headerField(text: String): ModField? {
        val n = text.trim().lowercase()
        return table.firstOrNull { isHeaderKey(it.field.key) && it.field.key.lowercase() == n }?.field
    }

    private fun fieldByKey(keyText: String): ModField? {
        val n = fold(keyText).trim().lowercase()
        if (n.isEmpty()) return null
        return table.firstOrNull { !isHeaderKey(it.field.key) && it.field.key.lowercase() == n }?.field
    }

    private fun score(q: String, field: ModField): Int {
        var best = 0
        for (name in listOf(field.key, field.label)) {
            best = maxOf(best, matchScore(q, normalize(name)))
        }
        if (normalize(field.help).contains(q)) best = maxOf(best, 20)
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

    /** 返回段头所在行号；找不到返回 null。 */
    private fun headerIndex(lines: List<String>, header: String): Int? {
        val target = header.lowercase()
        for (i in lines.indices) {
            if (fold(content(lines[i])).trim().lowercase() == target) return i
        }
        return null
    }

    /** 段正文的行号区间（不含段头），到下一个段头或文件末尾为止。 */
    private fun sectionRange(lines: List<String>, header: Int): IntRange {
        val start = header + 1
        var end = start
        while (end < lines.size && !fold(content(lines[end])).trim().startsWith("[")) end++
        return start until end
    }

    private fun appendBlock(text: String, newline: String, line: String?, section: String): String {
        val sb = StringBuilder(text)
        if (text.isNotEmpty() && !text.endsWith("\n")) sb.append(newline)
        sb.append(section).append(newline)
        if (line != null) sb.append(line).append(newline)
        return sb.toString()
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

    private fun content(line: String): String = line.removeSuffix("\n").removeSuffix("\r")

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
