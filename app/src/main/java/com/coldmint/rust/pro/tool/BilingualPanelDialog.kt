package com.coldmint.rust.pro.tool

import android.content.Context
import com.coldmint.rust.core.database.code.CodeDataBase
import com.coldmint.rust.core.semanticChecks.parseIni
import com.coldmint.rust.core.semanticChecks.sectionEnName
import com.coldmint.rust.core.semanticChecks.toEnKey
import com.coldmint.rust.pro.EditActivity
import com.coldmint.rust.pro.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * 中文对照面板（手机工程「中文显示层」的 Android 形态）：
 * 编辑器菜单打开，按节列出「英文原文 → 中文译名」对照（行号定位，点击跳行）。
 * 纯只读显示，不写盘——磁盘内容不受影响（显示层不落盘）。
 *
 * 与旧 Tauri 版的差异：旧版在编辑器行上方内嵌双语标签（CodeMirror widget 装饰）；
 * sora-editor 无行内装饰扩展点，此处以对照面板替代（键盘上仍可直接写中文键，
 * 保存时经词典回译为英文）。
 */
object BilingualPanelDialog {

    private class Row(val line: Int, val text: String)

    fun show(activity: EditActivity, editor: CodeEditor) {
        val content = editor.text.toString()
        activity.viewModel.executorService.submit {
            val db = CodeDataBase.getInstance(activity)
            val codeToZh = HashMap<String, String>()
            val zhToCode = HashMap<String, String>()
            for (info in db.getCodeDao().getAll()) {
                if (info.translate.isNullOrEmpty()) continue
                if (!codeToZh.containsKey(info.code)) codeToZh[info.code] = info.translate
                if (!zhToCode.containsKey(info.translate)) zhToCode[info.translate] = info.code
            }
            val secToZh = HashMap<String, String>()
            for (s in db.getSectionDao().getAll()) {
                if (!s.translate.isNullOrEmpty()) secToZh[s.code] = s.translate
            }
            val zhToEn: (String) -> String? = { key -> zhToCode[key] }

            val rows = mutableListOf<Row>()
            for (sec in parseIni(content).sections) {
                val enSection = sectionEnName(sec, null)
                val sectionZh = secToZh[enSection]
                rows.add(
                    Row(
                        sec.startLine,
                        if (sectionZh != null) "[${sec.name}] → $sectionZh" else "[${sec.name}]"
                    )
                )
                for (kv in sec.kvs) {
                    val enKey = toEnKey(kv.key, zhToEn)
                    val keyZh = codeToZh[enKey]
                    val valueText = if (kv.value.length > 40) kv.value.take(40) + "…" else kv.value
                    rows.add(
                        Row(
                            kv.line,
                            if (keyZh != null) "  ${kv.key}: $valueText → $keyZh" else "  ${kv.key}: $valueText"
                        )
                    )
                }
            }
            activity.runOnUiThread { showList(activity, editor, rows) }
        }
    }

    private fun showList(activity: EditActivity, editor: CodeEditor, rows: List<Row>) {
        if (rows.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.bilingual_outline)
                .setMessage(R.string.bilingual_outline_empty)
                .setPositiveButton(R.string.dialog_ok, null)
                .show()
            return
        }
        val items = rows.map { it.text }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.bilingual_outline)
            .setItems(items) { _, which ->
                editor.jumpToLine(rows[which].line - 1)
            }
            .setNegativeButton(R.string.dialog_ok, null)
            .show()
    }
}
