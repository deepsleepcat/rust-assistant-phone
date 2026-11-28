package com.coldmint.rust.pro.tool

import android.content.Context
import com.coldmint.rust.core.database.code.CodeDataBase
import com.coldmint.rust.core.semanticChecks.CodeLookupResult
import com.coldmint.rust.core.semanticChecks.SemanticCheckContext
import com.coldmint.rust.core.semanticChecks.SemanticCheckOptions
import com.coldmint.rust.core.semanticChecks.SemanticIssue
import com.coldmint.rust.core.semanticChecks.SemanticSeverity
import com.coldmint.rust.core.semanticChecks.runSemanticChecks

/**
 * 语义检查器与本地词典库的桥（手机工程 semanticChecks 功能接入点）：
 * - 从 CodeDataBase 构建检查上下文（代码表查询 / 中文回译 / 节名译名 / 候选键池）；
 * - 对编辑器当前内容运行全部启用的规则；
 * - 结果格式化为对话框列表项（行号 + 级别 + 原因）。
 *
 * 全部方法均为阻塞调用（Room 查询 + 规则执行），必须在后台线程调用；
 * 结果展示由调用方在主线程完成。
 */
object SemanticCheckBridge {

    /** 从词典库构建检查上下文（阻塞；后台线程调用） */
    fun buildContext(context: Context, fileName: String?): SemanticCheckContext {
        val db = CodeDataBase.getInstance(context)
        val allCode = db.getCodeDao().getAll()
        val byCode = HashMap<String, CodeLookupResult>(allCode.size)
        val translateToCode = HashMap<String, String>(allCode.size)
        for (info in allCode) {
            if (!byCode.containsKey(info.code.lowercase())) {
                byCode[info.code.lowercase()] = CodeLookupResult(
                    type = info.type,
                    description = info.description,
                    demo = info.demo,
                    addVersion = info.addVersion,
                    removeVersion = info.removeVersion
                )
            }
            if (!info.translate.isNullOrEmpty() && !translateToCode.containsKey(info.translate)) {
                translateToCode[info.translate] = info.code
            }
        }
        val sections = db.getSectionDao().getAll()
        val sectionDict = HashMap<String, String>(sections.size)
        for (s in sections) {
            if (!s.translate.isNullOrEmpty() && !sectionDict.containsKey(s.translate)) {
                sectionDict[s.translate] = s.code
            }
        }
        return SemanticCheckContext(
            findCode = { key ->
                byCode[key.lowercase()] ?: translateToCode[key]?.let { byCode[it.lowercase()] }
            },
            zhToEn = { key -> translateToCode[key] },
            keyZhToEn = { key -> translateToCode[key] },
            sectionZhToEn = sectionDict,
            codes = allCode.map { it.code },
            file = fileName
        )
    }

    /** 运行全部启用的规则（阻塞；后台线程调用），按行号排序 */
    fun runChecks(context: Context, content: String, fileName: String?): List<SemanticIssue> {
        val ctx = buildContext(context, fileName)
        return runSemanticChecks(content, SemanticCheckOptions(ctx = ctx)).sortedBy { it.line }
    }

    /** 格式化单条结果为列表项文本 */
    fun formatIssue(issue: SemanticIssue): String {
        val level = when (issue.severity) {
            SemanticSeverity.ERROR -> "错误"
            SemanticSeverity.WARNING -> "警告"
            SemanticSeverity.INFO -> "提示"
        }
        return "行 ${issue.line} [$level] ${issue.message}"
    }
}
