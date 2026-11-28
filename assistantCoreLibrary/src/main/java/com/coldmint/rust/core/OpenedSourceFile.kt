package com.coldmint.rust.core

import com.coldmint.rust.core.tool.FileOperator
import java.io.File

/**
 * 打开的源文件类（用于存储打开的源文件信息）
 * @author Cold Mint
 * @date 2022/2/4 16:29
 *
 * 手机工程移植增强（显示层不落盘 + 外部修改检测）：
 * - [rawDisk]：打开/重载时的磁盘原文。保存时做行级对齐——
 *   未改动的行逐字节用磁盘原文（不破坏原文），只有改动的行走词典回译；
 * - [diskLastModified]/[diskLength]：打开/重载/保存时的磁盘状态基线，
 *   供保存前检测外部修改（其它应用/AI 工具改了文件）。
 */
data class OpenedSourceFile(val file: File) {

    //次改造方法传入文件路径
    constructor(filePath: String) : this(File(filePath))

    //次构造方法传入源文件
    constructor(sourceFile: SourceFile) : this(sourceFile.file)

    //代码翻译(编辑框显示内容)
    private var translation: String = ""

    //是否需要保存
    private var needSave = false

    //临时的内容（未保存的）
    private var temText: String? = null

    //磁盘原文（打开/重载/上次保存时磁盘上的内容；行级精确回译的基准）
    private var rawDisk: String? = null

    //磁盘状态基线（外部修改检测用）
    private var diskLastModified: Long = -1
    private var diskLength: Long = -1

    /**
     * 获取编辑框显示的内容
     * @return String
     */
    fun getEditText(): String {
        return temText ?: translation
    }

    /**
     * 编辑框内容是否有更改
     * @param text String 编辑框内容
     * @return Boolean 是否改变
     */
    fun isChanged(text: String): Boolean {
        val result = translation != text
        if (result) {
            temText = text
        }
        needSave = result
        return result
    }


    /**
     * 是否需要保存
     * @return Boolean
     */
    fun isNeedSave(): Boolean {
        return needSave
    }


    /**
     * 保存文件（含行级精确回译）：
     * 编辑器当前内容与打开时的显示层逐行比对——未改动的行直接用磁盘原文
     *（逐字节保留，杜绝全文往返翻译破坏原文），改动的行使用传入的回译结果。
     * 行数不一致（增删行）无法可靠对齐时，回退为全文回译结果（与原行为一致）。
     * @param code String 编辑器内容的词典回译结果（保存候选内容）
     * @return Boolean 是否保存成功
     */
    fun save(code: String): Boolean {
        val finalCode = reconcile(code)
        val save = FileOperator.writeFile(file, finalCode)
        if (save) {
            needSave = false
            val finalTemText = temText
            if (finalTemText != null) {
                translation = finalTemText
            }
            //保存成功：磁盘原文与状态基线更新为刚写入的内容
            rawDisk = finalCode
            recordDiskState()
        }
        return save
    }

    /**
     * 行级精确回译：显示层未改动的行 → 磁盘原文；改动的行 → 词典回译结果。
     * 前后缀对齐后中段行数一致才启用，否则回退全文回译。
     */
    private fun reconcile(code: String): String {
        val raw = rawDisk ?: return code
        val current = temText ?: return code
        val base = translation
        if (raw == code) return code //已无差异（英文模式/无中文）
        val rawLines = raw.split("\r\n", "\n")
        val baseLines = base.split("\r\n", "\n")
        val curLines = current.split("\r\n", "\n")
        val codeLines = code.split("\r\n", "\n")
        if (baseLines.size != rawLines.size || curLines.size != codeLines.size) return code
        //前缀对齐
        var prefix = 0
        val minStart = minOf(baseLines.size, curLines.size)
        while (prefix < minStart && baseLines[prefix] == curLines[prefix]) prefix++
        //后缀对齐
        var suffix = 0
        val maxSuffix = minOf(baseLines.size, curLines.size) - prefix
        while (suffix < maxSuffix &&
            baseLines[baseLines.size - 1 - suffix] == curLines[curLines.size - 1 - suffix]
        ) suffix++
        val baseChanged = baseLines.size - prefix - suffix
        val curChanged = curLines.size - prefix - suffix
        if (baseChanged != curChanged) return code //增删行：无法可靠对齐，回退全文回译
        val out = mutableListOf<String>()
        for (i in curLines.indices) {
            out.add(
                if (i < prefix || i >= curLines.size - suffix) {
                    //未改动：逐字节用磁盘原文
                    if (i < rawLines.size) rawLines[i] else codeLines[i]
                } else {
                    //改动行：词典回译结果
                    codeLines[i]
                }
            )
        }
        val crlf = raw.contains("\r\n")
        return if (crlf) out.joinToString("\r\n") else out.joinToString("\n")
    }

    /**
     * 设置翻译内容（打开/重载时编辑器显示层）
     * @param text String
     */
    fun setTranslation(text: String) {
        translation = text
    }

    /**
     * 记录磁盘原文与状态基线（打开/重载时调用；保存成功后自动更新）
     * @param rawContent String 磁盘上的原始内容（未经词典翻译）
     */
    fun recordRawDisk(rawContent: String) {
        rawDisk = rawContent
        recordDiskState()
    }

    /**
     * 记录磁盘状态基线（mtime/size）
     */
    fun recordDiskState() {
        diskLastModified = file.lastModified()
        diskLength = file.length()
    }

    /**
     * 是否被外部修改（磁盘 mtime/size 与基线不符；基线未记录时返回 false 不误报）
     * @return Boolean
     */
    fun isExternallyModified(): Boolean {
        if (diskLastModified < 0) return false
        return file.lastModified() != diskLastModified || file.length() != diskLength
    }

    /**
     * 丢弃本地未保存修改（外部冲突选「重新载入」时用；显示层由调用方重新翻译设置）
     */
    fun discardTemp() {
        temText = null
        needSave = false
    }

}
