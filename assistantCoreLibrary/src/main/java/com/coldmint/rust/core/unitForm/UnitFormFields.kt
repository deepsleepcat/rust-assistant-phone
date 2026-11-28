package com.coldmint.rust.core.unitForm

/**
 * 单位表单字段元数据（移植自手机工程 unitFormFields.ts）：
 * Core/Graphics/Attack/Movement/Turret 五组常用字段的表单定义——
 * 类型、默认值、必填/推荐标注、说明、枚举选项。
 */

enum class UnitFieldType {
    NUMBER,
    TEXT,
    BOOLEAN,
    ENUM,
    RESOURCE
}

data class UnitFieldDef(
    /** 英文键名（写回文件的键） */
    val key: String,
    /** 中文显示名 */
    val label: String,
    val type: UnitFieldType,
    /** 必填（缺失即报错） */
    val required: Boolean = false,
    /** 推荐（缺失给提示） */
    val recommended: Boolean = false,
    /** 默认值（新单位生成/缺失时展示） */
    val defaultValue: String? = null,
    /** 中文说明（悬停展示） */
    val description: String = "",
    /** enum 选项（值 → 中文） */
    val options: Map<String, String>? = null,
    /** 数字最小/最大值（非法值即时提示） */
    val min: Double? = null,
    val max: Double? = null,
    /** text 类型正则校验（patternMessage 为不匹配时的提示） */
    val pattern: Regex? = null,
    val patternMessage: String? = null,
    /** resource 类型允许的扩展名（小写） */
    val resourceExts: List<String>? = null
)

data class UnitFieldGroup(
    /** 节名（[core] 等） */
    val section: String,
    /** 中文节名 */
    val label: String,
    val fields: List<UnitFieldDef>
)

/** movementType 枚举（value_type.json movementType.list） */
private val MOVEMENT_TYPES = linkedMapOf(
    "NONE" to "无（固定）",
    "LAND" to "陆地",
    "BUILDING" to "建筑（固定）",
    "AIR" to "空中",
    "WATER" to "水面",
    "HOVER" to "悬浮",
    "OVER_CLIFF" to "可越悬崖",
    "OVER_CLIFF_WATER" to "可越悬崖+水面"
)

private val BOOLEAN_OPTIONS = linkedMapOf("true" to "是", "false" to "否")

/** 图片资源扩展名 */
private val IMAGE_EXTS = listOf("png", "jpg", "jpeg", "gif", "webp", "bmp")

/** 单位表单五组字段（按官方单位文件常用键编排） */
val UNIT_FORM_GROUPS: List<UnitFieldGroup> = listOf(
    UnitFieldGroup(
        section = "core",
        label = "核心 Core",
        fields = listOf(
            UnitFieldDef("name", "单位名（唯一标识）", UnitFieldType.TEXT, required = true,
                description = "单位内部唯一标识，小驼峰命名（如 myTank）；显示名用 displayLocaleKey"),
            UnitFieldDef("displayLocaleKey", "显示名键", UnitFieldType.TEXT,
                description = "游戏内显示名称的本地化键（如 myTank 或中文字符串）"),
            UnitFieldDef("price", "造价", UnitFieldType.NUMBER, defaultValue = "300", min = 0.0,
                description = "建造花费的资源数（免费单位用 0）"),
            UnitFieldDef("maxHp", "生命值", UnitFieldType.NUMBER, required = true, defaultValue = "500", min = 1.0,
                description = "最大生命值，必须为正数"),
            UnitFieldDef("mass", "质量", UnitFieldType.NUMBER, defaultValue = "500", min = 1.0,
                description = "单位质量，影响碰撞与冲击"),
            UnitFieldDef("radius", "半径", UnitFieldType.NUMBER, defaultValue = "10", min = 1.0,
                description = "单位碰撞/选中半径（像素）"),
            UnitFieldDef("techLevel", "科技等级", UnitFieldType.NUMBER, defaultValue = "1", min = 1.0, max = 4.0,
                description = "科技等级（1-4，影响建造解锁）"),
            UnitFieldDef("buildSpeed", "建造速度", UnitFieldType.TEXT, defaultValue = "20s",
                description = "建造耗时（如 20s = 20 秒）"),
            UnitFieldDef("isBio", "生物单位", UnitFieldType.ENUM, options = BOOLEAN_OPTIONS, defaultValue = "false",
                description = "是否为生物单位（受治疗/感染类效果影响）")
        )
    ),
    UnitFieldGroup(
        section = "graphics",
        label = "图形 Graphics",
        fields = listOf(
            UnitFieldDef("image", "单位图片", UnitFieldType.RESOURCE, recommended = true, resourceExts = IMAGE_EXTS,
                description = "单位本体图片（相对单位目录）"),
            UnitFieldDef("image_wreak", "残骸图片", UnitFieldType.RESOURCE, resourceExts = IMAGE_EXTS,
                description = "单位被摧毁后的残骸图片（可留空）"),
            UnitFieldDef("image_turret", "炮塔图片", UnitFieldType.RESOURCE, resourceExts = IMAGE_EXTS,
                description = "炮塔图片（NONE = 无炮塔）"),
            UnitFieldDef("image_shadow", "阴影图片", UnitFieldType.RESOURCE, resourceExts = IMAGE_EXTS,
                description = "单位阴影（AUTO = 自动生成）"),
            UnitFieldDef("shadowOffsetX", "阴影偏移 X", UnitFieldType.NUMBER, defaultValue = "0",
                description = "阴影水平偏移（像素）"),
            UnitFieldDef("shadowOffsetY", "阴影偏移 Y", UnitFieldType.NUMBER, defaultValue = "0",
                description = "阴影垂直偏移（像素）"),
            UnitFieldDef(
                "drawLayer", "绘制层", UnitFieldType.ENUM, defaultValue = "ground",
                options = linkedMapOf(
                    "ground" to "地面", "ground2" to "地面 2", "air" to "空中", "underwater" to "水下",
                    "bottom" to "底层", "top" to "顶层", "experimentals" to "实验层", "wreaks" to "残骸层"
                ),
                description = "单位所在绘制层（决定与地面单位的遮挡关系）"
            ),
            UnitFieldDef("total_frames", "总帧数", UnitFieldType.NUMBER, defaultValue = "1", min = 1.0,
                description = "单位动画总帧数（多帧动画时使用）")
        )
    ),
    UnitFieldGroup(
        section = "attack",
        label = "攻击 Attack",
        fields = listOf(
            UnitFieldDef("canAttack", "可以攻击", UnitFieldType.ENUM, options = BOOLEAN_OPTIONS, defaultValue = "true",
                description = "是否具备攻击能力"),
            UnitFieldDef("maxAttackRange", "最大攻击距离", UnitFieldType.NUMBER, defaultValue = "200", min = 1.0,
                description = "攻击最大射程（像素）"),
            UnitFieldDef(
                "shootDelay", "射击间隔", UnitFieldType.TEXT, defaultValue = "20",
                pattern = Regex("""^\d+(\.\d+)?s?$"""),
                patternMessage = "格式：数字或数字+s（如 20 或 5s）",
                description = "两次攻击之间的间隔（帧或秒，如 20 或 5s）"
            ),
            UnitFieldDef("turretTurnSpeed", "炮塔转向速度", UnitFieldType.NUMBER, defaultValue = "1", min = 0.0,
                description = "炮塔旋转速度"),
            UnitFieldDef("turretSize", "炮塔尺寸", UnitFieldType.NUMBER, defaultValue = "10", min = 1.0,
                description = "炮塔碰撞/显示尺寸")
        )
    ),
    UnitFieldGroup(
        section = "movement",
        label = "移动 Movement",
        fields = listOf(
            UnitFieldDef("movementType", "移动类型", UnitFieldType.ENUM, defaultValue = "LAND", options = MOVEMENT_TYPES,
                description = "单位移动方式（空中/陆地/水面等）"),
            UnitFieldDef("moveSpeed", "移动速度", UnitFieldType.NUMBER, defaultValue = "1", min = 0.0,
                description = "移动速度（0 = 该形态不可移动）"),
            UnitFieldDef("moveAccelerationSpeed", "加速度", UnitFieldType.NUMBER, defaultValue = "0.02", min = 0.0,
                description = "起步加速度"),
            UnitFieldDef("moveDecelerationSpeed", "减速度", UnitFieldType.NUMBER, defaultValue = "0.02", min = 0.0,
                description = "停止减速度"),
            UnitFieldDef("maxTurnSpeed", "转向速度", UnitFieldType.NUMBER, defaultValue = "1", min = 0.0,
                description = "最大转向速度"),
            UnitFieldDef("turnAcceleration", "转向加速度", UnitFieldType.NUMBER, defaultValue = "0.03", min = 0.0,
                description = "转向加速度")
        )
    ),
    UnitFieldGroup(
        section = "turret",
        label = "炮塔 Turret",
        fields = listOf(
            UnitFieldDef("x", "炮塔 X 坐标", UnitFieldType.NUMBER, defaultValue = "0",
                description = "炮塔相对单位中心的水平偏移（像素）"),
            UnitFieldDef("y", "炮塔 Y 坐标", UnitFieldType.NUMBER, defaultValue = "0",
                description = "炮塔相对单位中心的垂直偏移（像素）"),
            UnitFieldDef("projectile", "弹体", UnitFieldType.TEXT, recommended = true, defaultValue = "1",
                description = "弹体引用（编号 1-3 或自定义弹体名，需定义 [projectile_xxx] 节）"),
            UnitFieldDef("size", "炮塔尺寸", UnitFieldType.NUMBER, defaultValue = "10", min = 1.0,
                description = "炮塔显示尺寸"),
            UnitFieldDef("idleDir", "待机朝向", UnitFieldType.NUMBER, defaultValue = "0",
                description = "待机时炮塔朝向（角度）"),
            UnitFieldDef("shoot_sound", "开火音效", UnitFieldType.TEXT,
                description = "开火音效码名（如 missile_fire / cannon_firing）或项目内音效文件路径；NONE = 无声")
        )
    )
)

/** 按键查字段定义（跨组；大小写不敏感） */
fun findUnitField(key: String): UnitFieldDef? {
    val lower = key.lowercase()
    for (g in UNIT_FORM_GROUPS) {
        val f = g.fields.firstOrNull { it.key.lowercase() == lower }
        if (f != null) return f
    }
    return null
}

/** 按节名找组：精确匹配；炮塔组前缀匹配（官方节名是 [turret_1]/[turret_body] 等变体） */
fun findUnitGroup(section: String): UnitFieldGroup? {
    val lower = section.lowercase()
    val exact = UNIT_FORM_GROUPS.firstOrNull { it.section.lowercase() == lower }
    if (exact != null) return exact
    if (Regex("""^turret(?:_|$)""").containsMatchIn(lower)) {
        return UNIT_FORM_GROUPS.firstOrNull { it.section == "turret" }
    }
    return null
}
