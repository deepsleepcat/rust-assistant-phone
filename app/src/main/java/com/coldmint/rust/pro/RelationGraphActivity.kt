package com.coldmint.rust.pro

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.coldmint.rust.core.relationGraph.RefKind
import com.coldmint.rust.core.relationGraph.buildRelationGraph
import com.google.android.material.appbar.MaterialToolbar
import java.io.File
import java.util.concurrent.Executors

/**
 * 模组关系图（移植自手机工程「模组关系图」）：
 * 扫描模组内全部单位文件，构建 单位 → 图片/音效/弹体/炮塔 引用关系，
 * 悬空引用红色、跨模组引用橙色，供用户一目了然发现断链。
 *
 * 展示为分组报告（统计概览 → 悬空引用 → 跨模组引用 → 各单位引用明细）。
 */
class RelationGraphActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var container: LinearLayout
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val modPath = intent.getStringExtra("modPath") ?: ""
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val toolbar = MaterialToolbar(this).apply {
            title = getString(R.string.relation_graph)
            setTitleTextColor(0xFF212121.toInt())
        }
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        statusView = TextView(this).apply {
            text = getString(R.string.relation_graph_scanning)
            setPadding(dp(20), dp(24), dp(20), dp(8))
            textSize = 14f
        }
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
            //统计行放进滚动区顶部（独立放会被 MATCH_PARENT 的滚动区挤出屏幕）
            addView(statusView)
        }
        val scroll = ScrollView(this).apply { addView(container) }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        executor.submit {
            val data = try {
                buildRelationGraph(File(modPath)) { done, total ->
                    runOnUiThread {
                        statusView.text = getString(R.string.relation_graph_progress, done, total)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusView.text = getString(R.string.relation_graph_error, e.message)
                }
                return@submit
            }
            runOnUiThread { render(data.units.size, data) }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(
        content: String,
        color: Int = 0xFF212121.toInt(),
        size: Float = 14f,
        bold: Boolean = false
    ): TextView = TextView(this).apply {
        this.text = content
        setTextColor(color)
        textSize = size
        setPadding(dp(4), dp(6), dp(4), dp(2))
        if (bold) {
            paint.isFakeBoldText = true
        }
    }

    private fun kindName(kind: RefKind): String = when (kind) {
        RefKind.IMAGE -> getString(R.string.relation_kind_image)
        RefKind.AUDIO -> getString(R.string.relation_kind_audio)
        RefKind.UNIT -> getString(R.string.relation_kind_unit)
        RefKind.TURRET -> getString(R.string.relation_kind_turret)
    }

    private fun render(unitCount: Int, data: com.coldmint.rust.core.relationGraph.RelationGraphData) {
        container.removeAllViews()
        //统计行重挂到列表顶部（removeAllViews 会把它一并清掉）
        container.addView(statusView)
        statusView.text = getString(
            R.string.relation_graph_summary,
            unitCount,
            data.totalRefs,
            data.missingRefs.size,
            data.crossModRefs.size
        )

        // 悬空引用（红色）
        if (data.missingRefs.isNotEmpty()) {
            container.addView(
                text(getString(R.string.relation_missing_title, data.missingRefs.size), 0xFFD32F2F.toInt(), 15f, true)
            )
            for (m in data.missingRefs) {
                container.addView(
                    text(
                        getString(R.string.relation_missing_item, m.file, m.line, kindName(m.kind), m.ref),
                        0xFFD32F2F.toInt(),
                        13f
                    )
                )
            }
        }

        // 跨模组引用（橙色）
        if (data.crossModRefs.isNotEmpty()) {
            container.addView(
                text(getString(R.string.relation_crossmod_title, data.crossModRefs.size), 0xFFEF6C00.toInt(), 15f, true)
            )
            for (c in data.crossModRefs) {
                container.addView(
                    text(
                        getString(R.string.relation_crossmod_item, kindName(c.kind), c.ref, c.count),
                        0xFFEF6C00.toInt(),
                        13f
                    )
                )
            }
        }

        // 各单位引用明细
        container.addView(text(getString(R.string.relation_units_title), 0xFF212121.toInt(), 15f, true))
        for (unit in data.units) {
            container.addView(
                text(
                    getString(R.string.relation_unit_item, unit.name, unit.refs.size),
                    0xFF212121.toInt(),
                    14f,
                    true
                )
            )
            for (ref in unit.refs) {
                val color = when {
                    ref.missing -> 0xFFD32F2F.toInt()
                    ref.crossMod -> 0xFFEF6C00.toInt()
                    else -> 0xFF616161.toInt()
                }
                val linesText = ref.lines.take(3).joinToString(",")
                container.addView(
                    text(
                        getString(R.string.relation_ref_item, kindName(ref.kind), ref.target, linesText),
                        color,
                        13f
                    )
                )
            }
        }
        if (data.units.isEmpty()) {
            container.addView(text(getString(R.string.relation_no_units), 0xFF616161.toInt()))
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }
}
