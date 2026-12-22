package app.s21cam

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.min

/** Ícones desenhados à mão (estilo iPhone): LIVE = círculos concentricos (riscado quando desligado), STYLES = grade de pontos. */
class IconView(ctx: Context, private val type: Type) : View(ctx) {
    enum class Type { LIVE, STYLES }

    var on = false
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
    }

    override fun onMeasure(w: Int, h: Int) {
        val s = (48 * resources.displayMetrics.density).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) * 0.30f
        p.color = if (on) 0xFFFFD60A.toInt() else Color.WHITE

        when (type) {
            Type.LIVE -> {
                p.style = Paint.Style.STROKE
                c.drawCircle(cx, cy, r, p)
                c.drawCircle(cx, cy, r * 0.55f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(cx, cy, r * 0.18f, p)
                if (!on) {
                    p.style = Paint.Style.STROKE
                    c.drawLine(cx - r * 1.2f, cy + r * 1.2f, cx + r * 1.2f, cy - r * 1.2f, p)
                }
            }
            Type.STYLES -> {
                p.style = Paint.Style.FILL
                val d = r * 0.8f
                for (i in -1..1) for (j in -1..1) c.drawCircle(cx + i * d, cy + j * d, 4.5f, p)
            }
        }
    }
}
