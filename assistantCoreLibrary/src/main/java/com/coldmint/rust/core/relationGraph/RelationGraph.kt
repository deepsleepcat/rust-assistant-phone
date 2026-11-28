package com.coldmint.rust.core.relationGraph

import com.coldmint.rust.core.semanticChecks.BUILTIN_UNITS
import com.coldmint.rust.core.semanticChecks.ParsedSection
import com.coldmint.rust.core.semanticChecks.parseIni
import com.coldmint.rust.core.semanticChecks.parseUnitListValue
import com.coldmint.rust.core.semanticChecks.sectionEnName
import com.coldmint.rust.core.semanticChecks.toEnKey
import java.io.File

/**
 * 模组关系图数据（移植自手机工程 relationGraph.ts）：
 * 单位 → 图片/音效/弹体/炮塔引用关系。
 *
 * - 每个单位文件（含 [core] 节）提取引用边：图片/音效按扩展名，单位引用按
 *   builtFrom_N_name/convertTo/spawnUnit 等（与危险单位引用检查同一套键）；
 * - 缺失标记：图片/音效路径不在项目文件清单 → 悬空引用（图上红色）；
 *   ROOT:/CUSTOM:/SHARED: 前缀 = 跨模组引用（存在性无法在本项目验证，标橙不标红）；
 */

enum class RefKind {
    IMAGE,
    AUDIO,
    UNIT,
    TURRET
}

/** 单条引用边（同一引用出现在多行时合并，lines 全部保留供跳转） */
data class RefEdge(
    val kind: RefKind,
    /** 引用目标：资源相对路径 / 单位名 / turret_N */
    val target: String,
    /** 引用行号（1 基；跳转取第一个） */
    val lines: List<Int>,
    /** 目标不存在（悬空引用，图上红色） */
    val missing: Boolean,
    /** 跨模组引用（ROOT:/CUSTOM:/SHARED: 前缀；存在性无法验证，橙色） */
    val crossMod: Boolean
)

data class UnitNode(
    /** 相对模组根的 posix 路径 */
    val file: String,
    /** [core] name（缺失时回退文件名） */
    val name: String,
    val refs: List<RefEdge>
)

data class MissingRef(
    val file: String,
    val line: Int,
    val kind: RefKind,
    val ref: String
)

data class CrossModRef(
    val ref: String,
    val kind: RefKind,
    val count: Int,
    /** 引用样例（文件:行） */
    val samples: List<String>
)

data class RelationGraphData(
    val units: List<UnitNode>,
    val missingRefs: List<MissingRef>,
    val crossModRefs: List<CrossModRef>,
    /** 全部引用边数（含缺失/跨模组） */
    val totalRefs: Int
)

private val IMAGE_EXTS = setOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp")
private val AUDIO_EXTS = setOf(".ogg", ".wav", ".mp3", ".flac")
/** 引用单位的键（小写；与危险单位引用检查一致） */
private val UNIT_REF_KEYS = setOf("convertto", "spawnunit", "spawnunits")
/** 游戏特殊值（单位引用不检查存在性） */
private val SPECIAL_UNIT_VALUES = setOf("none", "ignore", "auto", "this", "self")
/** 跨模组前缀（值以这些前缀开头 = 引用其他模组/游戏内置资源）。
 * 注：core: 为官方游戏内置资源前缀（如 CORE:tanks/tank.png），桌面版未收录，
 * 按桌面版行为会误标为悬空引用——这里修正归入跨模组（橙色）。 */
private val CROSS_MOD_PREFIXES = listOf("root:", "custom:", "shared:", "core:")
/** 单文件检查上限（防超大文件拖慢） */
private const val MAX_FILE_CHARS = 2 * 1024 * 1024

/** 按顶层逗号分段；括号内逗号（包括中文逗号）属于参数内容。 */
private fun splitTopLevelConfigValue(value: String): List<String> {
    val parts = mutableListOf<String>()
    var depth = 0
    var start = 0
    for (i in value.indices) {
        val char = value[i]
        when {
            char == '(' -> depth++
            char == ')' -> depth = maxOf(0, depth - 1)
            (char == ',' || char == '，') && depth == 0 -> {
                parts.add(value.slice(start until i))
                start = i + 1
            }
        }
    }
    parts.add(value.slice(start until value.length))
    return parts
}

/** 从值里提取资源路径 token（多帧 a.png;b.png、逗号/空格分隔都拆开） */
private fun extractPathTokens(value: String): List<String> =
    splitTopLevelConfigValue(value.replace(';', ','))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .filter { !it.startsWith("\${") && !it.contains("\${") } // 变量引用跳过

/** 按扩展名分类资源路径（非资源路径返回 null） */
private fun classifyPath(token: String): RefKind? {
    val dot = token.lastIndexOf('.')
    if (dot < 0) return null
    val ext = token.slice(dot until token.length).lowercase()
    if (IMAGE_EXTS.contains(ext)) return RefKind.IMAGE
    if (AUDIO_EXTS.contains(ext)) return RefKind.AUDIO
    return null
}

/** 递归收集模组目录下的全部文件（相对 posix 路径；跳过 .nomedia 与隐藏目录） */
private fun collectFiles(dir: File, prefix: String, out: MutableList<String>) {
    val children = dir.listFiles() ?: return
    for (child in children) {
        if (child.name.startsWith(".")) continue
        val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
        if (child.isDirectory) collectFiles(child, rel, out) else out.add(rel)
    }
}

/**
 * 构建关系图。@param modDir 模组根目录（File）；进度回调可选。
 */
fun buildRelationGraph(
    modDir: File,
    onProgress: ((done: Int, total: Int) -> Unit)? = null
): RelationGraphData {
    val allFiles = mutableListOf<String>()
    collectFiles(modDir, "", allFiles)
    val fileSet = allFiles.map { it.replace('\\', '/').lowercase() }.toSet()
    val iniFiles = allFiles.filter { Regex("""\.(ini|template)$""", RegexOption.IGNORE_CASE).containsMatchIn(it) }

    // 读全部单位文件（单趟），缓存内容
    data class Loaded(val rel: String, val content: String, val ini: com.coldmint.rust.core.semanticChecks.ParsedIni)

    val loaded = mutableListOf<Loaded>()
    for (rel in iniFiles) {
        val content = try {
            File(modDir, rel).readText(Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
        if (content.isEmpty() || content.length > MAX_FILE_CHARS) continue
        loaded.add(Loaded(rel, content, parseIni(content)))
    }
    // 单位名集合（全部文件的 [core].name）
    val unitNames = loaded.mapNotNull { l ->
        l.ini.sections.firstOrNull { sectionEnName(it, null) == "core" }
            ?.kvs?.firstOrNull { toEnKey(it.key, null).lowercase() == "name" }
            ?.value?.trim()
    }.filter { it.isNotEmpty() }.map { it.lowercase() }.toSet()

    val units = mutableListOf<UnitNode>()
    val missingRefs = mutableListOf<MissingRef>()
    val crossModMap = linkedMapOf<String, CrossModRef>()

    fun addRef(
        file: String,
        refs: MutableMap<String, RefEdge>,
        kind: RefKind,
        target: String,
        line: Int
    ) {
        val key = "$kind\u0000${target.lowercase()}"
        val existing = refs[key]
        if (existing != null) {
            if (!existing.lines.contains(line)) {
                refs[key] = existing.copy(lines = (existing.lines + line).sorted())
            }
            return
        }
        val crossMod = CROSS_MOD_PREFIXES.any { target.lowercase().startsWith(it) }
        var missing = false
        if (!crossMod) {
            when (kind) {
                RefKind.IMAGE, RefKind.AUDIO ->
                    // 资源路径：文件清单里存在才算存在（大小写不敏感 + 反斜杠归一化）
                    missing = !fileSet.contains(target.replace('\\', '/').lowercase())
                RefKind.UNIT -> {
                    val lref = target.lowercase()
                    missing = !(unitNames.contains(lref) ||
                        BUILTIN_UNITS.contains(lref) ||
                        SPECIAL_UNIT_VALUES.contains(lref) ||
                        lref.startsWith("custom:"))
                }
                RefKind.TURRET -> missing = false // turret 引用自身文件内，不标缺失
            }
        }
        refs[key] = RefEdge(kind, target, listOf(line), missing, crossMod)
        if (missing) missingRefs.add(MissingRef(file, line, kind, target))
        if (crossMod) {
            val agg = crossModMap[key]
                ?: CrossModRef(ref = target, kind = kind, count = 0, samples = emptyList())
            crossModMap[key] = agg.copy(
                count = agg.count + 1,
                samples = if (agg.samples.size < 5) agg.samples + listOf("$file:$line") else agg.samples
            )
        }
    }

    for ((index, l) in loaded.withIndex()) {
        val refs = linkedMapOf<String, RefEdge>()
        // 单位判定：存在 [core] 节（名称缺失回退文件名——名称缺失本身由检查器报）
        val core = l.ini.sections.firstOrNull { sectionEnName(it, null) == "core" } ?: continue
        val name = core.kvs.firstOrNull { toEnKey(it.key, null).lowercase() == "name" }
            ?.value?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: l.rel.split('/').lastOrNull() ?: l.rel

        for (section in l.ini.sections) {
            val secLower = sectionEnName(section, null)
            // 炮塔节：引用边（turret_N → 该节）
            val turretMatch = Regex("""^turret_(\d+)$""").find(secLower)
            if (turretMatch != null) {
                addRef(l.rel, refs, RefKind.TURRET, "turret_${turretMatch.groupValues[1]}", section.startLine)
            }
            for (kv in section.kvs) {
                val lower = toEnKey(kv.key, null).lowercase()
                // 图片/音效：值里的资源路径（按扩展名分类；NONE/AUTO 无扩展名自然跳过）
                for (token in extractPathTokens(kv.value)) {
                    val kind = classifyPath(token)
                    if (kind != null) addRef(l.rel, refs, kind, token, kv.line)
                }
                // 单位引用：builtFrom_N_name + convertTo/spawnUnit/spawnUnits
                val isBuiltFrom = Regex("""^builtfrom_\d+_name$""").containsMatchIn(lower)
                if (isBuiltFrom || UNIT_REF_KEYS.contains(lower)) {
                    for (ref in parseUnitListValue(kv.value)) {
                        if (ref.isNotEmpty()) addRef(l.rel, refs, RefKind.UNIT, ref, kv.line)
                    }
                }
            }
        }
        if (refs.isNotEmpty()) {
            units.add(UnitNode(file = l.rel, name = name, refs = refs.values.toList()))
        }
        if (onProgress != null && (index + 1) % 5 == 0) onProgress(index + 1, loaded.size)
    }
    onProgress?.invoke(loaded.size, loaded.size)

    units.sortBy { it.name }
    val sortedMissing = missingRefs.sortedWith(compareBy({ it.file }, { it.line }))
    val crossModRefs = crossModMap.values.sortedByDescending { it.count }
    val totalRefs = units.sumOf { it.refs.size }
    return RelationGraphData(units, sortedMissing, crossModRefs, totalRefs)
}
