package com.coldmint.rust.pro.tool

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.coldmint.rust.core.database.code.CodeDataBase
import com.coldmint.rust.core.unitForm.ApplyUnitFormOptions
import com.coldmint.rust.core.unitForm.ParseUnitFormOptions
import com.coldmint.rust.core.unitForm.UnitFieldDef
import com.coldmint.rust.core.unitForm.UnitFieldType
import com.coldmint.rust.core.unitForm.applyUnitFormValue
import com.coldmint.rust.core.unitForm.fillDefaults
import com.coldmint.rust.core.unitForm.findUnitField
import com.coldmint.rust.core.unitForm.findUnitGroup
import com.coldmint.rust.core.unitForm.isUnitFile
import com.coldmint.rust.core.unitForm.parseUnitForm
import com.coldmint.rust.pro.EditActivity
import com.coldmint.rust.pro.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * 单位表单对话框（手机工程「单位表单」功能的 Android 接入）：
 * - 编辑器菜单打开；仅单位文件（含 [core] 节）可用；
 * - 按组渲染常用字段（Core/Graphics/Attack/Movement/炮塔按实际节）；
 * - enum/boolean 用下拉，number/text/resource 用输入框；缺失字段显示「(缺失)」；
 * - 「应用修改」：只写回用户改动过的字段（applyUnitFormValue 保留注释/缩进/分隔符），
 *   后台线程串行应用，结果整体写回编辑器。
 */
object UnitFormDialog {

    /** 双向词典（中文显示层支持） */
    private class Dicts {
        val codeToTranslate = HashMap<String, String>()
        val translateToCode = HashMap<String, String>()

        fun zhToEn(key: String): String? = translateToCode[key]
        fun enToZh(key: String): String? = codeToTranslate[key]
    }

    private fun loadDicts(context: Context): Dicts {
        val dicts = Dicts()
        val db = CodeDataBase.getInstance(context)
        val all = db.getCodeDao().getAll()
        for (info in all) {
            if (info.translate.isNullOrEmpty()) continue
            if (!dicts.codeToTranslate.containsKey(info.code)) {
                dicts.codeToTranslate[info.code] = info.translate
            }
            if (!dicts.translateToCode.containsKey(info.translate)) {
                dicts.translateToCode[info.translate] = info.code
            }
        }
        //节名表并入 zhToEn：中文显示模式下编辑器里节名也是中文（[核心]），
        //parseUnitForm 的节名回译依赖它，否则整节匹配不上、表单全显示缺失
        for (s in db.getSectionDao().getAll()) {
            if (s.translate.isNullOrEmpty()) continue
            if (!dicts.translateToCode.containsKey(s.translate)) {
                dicts.translateToCode[s.translate] = s.code
            }
            if (!dicts.codeToTranslate.containsKey(s.code)) {
                dicts.codeToTranslate[s.code] = s.translate
            }
        }
        return dicts
    }

    /** 打开表单（菜单入口；内部处理线程切换） */
    fun show(activity: EditActivity, editor: CodeEditor) {
        val content = editor.text.toString()
        if (!isUnitFile(content)) {
            Snackbar.make(editor, R.string.unit_form_not_unit, Snackbar.LENGTH_SHORT).show()
            return
        }
        activity.viewModel.executorService.submit {
            val dicts = loadDicts(activity)
            val state = fillDefaults(parseUnitForm(content, ParseUnitFormOptions(dicts::zhToEn)))
            //诊断：定位表单字段缺失问题（词典规模 / 编辑器内容形态 / 解析结果）
            com.coldmint.rust.core.debug.LogCat.d(
                "单位表单",
                "词典规模=" + dicts.translateToCode.size +
                    " 内容首行=" + content.lineSequence().firstOrNull() +
                    " 解析节数=" + state.size
            )
            activity.runOnUiThread { showForm(activity, editor, content, state, dicts) }
        }
    }

    /** 单个输入控件的取值器 */
    private fun interface ValueInput {
        fun current(): String
    }

    private fun dp(activity: EditActivity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()

    private fun header(activity: EditActivity, text: String): TextView =
        TextView(activity).apply {
            this.text = text
            textSize = 16f
            setPadding(dp(activity, 4), dp(activity, 12), dp(activity, 4), dp(activity, 4))
        }

    private fun fieldLabel(activity: EditActivity, def: UnitFieldDef, missing: Boolean): TextView =
        TextView(activity).apply {
            this.text = buildString {
                append(def.label)
                if (missing) append(activity.getString(R.string.unit_form_missing))
            }
            textSize = 13f
            setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), 0)
        }

    private fun showForm(
        activity: EditActivity,
        editor: CodeEditor,
        originalContent: String,
        state: Map<String, List<com.coldmint.rust.core.unitForm.UnitFormValue>>,
        dicts: Dicts
    ) {
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), dp(activity, 8))
        }

        /** 记录 (节名, 英文键, 原始生效值, 取值器)——保存时逐项对比 */
        val inputs = mutableListOf<Triple<String, Pair<String, String>, ValueInput>>()

        for ((section, values) in state) {
            val group = findUnitGroup(section) ?: continue
            val groupTitle =
                if (section == group.section) group.label else "${group.label} [$section]"
            container.addView(header(activity, groupTitle))
            for (v in values) {
                val def = findUnitField(v.key) ?: continue
                container.addView(fieldLabel(activity, def, !v.present))
                when (def.type) {
                    UnitFieldType.ENUM -> {
                        val options = def.options ?: linkedMapOf()
                        if (options.isEmpty()) continue
                        val keys = options.keys.toList()
                        val labels = keys.map { options[it] ?: it }
                        val spinner = Spinner(activity).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            adapter = ArrayAdapter(
                                activity,
                                android.R.layout.simple_spinner_dropdown_item,
                                labels
                            )
                            setSelection(keys.indexOf(v.value).coerceAtLeast(0))
                        }
                        container.addView(spinner)
                        inputs.add(
                            Triple(section, Pair(v.key, v.value), ValueInput { keys[spinner.selectedItemPosition] })
                        )
                    }
                    else -> {
                        val edit = EditText(activity).apply {
                            setText(v.value)
                            hint = def.description
                            textSize = 13f
                            when (def.type) {
                                UnitFieldType.NUMBER ->
                                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                                        android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or
                                        android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                                else -> inputType = android.text.InputType.TYPE_CLASS_TEXT
                            }
                            isSingleLine = true
                        }
                        container.addView(edit)
                        inputs.add(
                            Triple(section, Pair(v.key, v.value), ValueInput { edit.text.toString() })
                        )
                    }
                }
            }
        }

        val scrollView = android.widget.ScrollView(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(container)
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.unit_form)
            .setView(scrollView)
            .setPositiveButton(R.string.unit_form_apply) { _, _ ->
                activity.viewModel.executorService.submit {
                    var current = originalContent
                    var changed = 0
                    for ((section, keyAndOriginal, input) in inputs) {
                        val value = input.current()
                        if (value == keyAndOriginal.second) continue // 未改动
                        current = applyUnitFormValue(
                            current,
                            section,
                            keyAndOriginal.first,
                            value,
                            ApplyUnitFormOptions(dicts::zhToEn, dicts::enToZh)
                        )
                        changed++
                    }
                    if (changed > 0) {
                        val result = current
                        activity.runOnUiThread {
                            editor.setText(result)
                            Snackbar.make(
                                editor,
                                activity.getString(R.string.unit_form_applied, changed),
                                Snackbar.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }
}
