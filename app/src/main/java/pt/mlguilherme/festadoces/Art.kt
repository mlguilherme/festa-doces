package pt.mlguilherme.festadoces

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin

object Art {
    val BASE = intArrayOf(
        Color.rgb(239, 45, 64),   // vermelho
        Color.rgb(255, 140, 20),  // laranja
        Color.rgb(255, 214, 30),  // amarelo
        Color.rgb(64, 196, 70),   // verde
        Color.rgb(40, 140, 255),  // azul
        Color.rgb(170, 60, 220)   // roxo
    )

    private val cache = HashMap<String, Bitmap>()

    fun lighter(c: Int, f: Float) = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * f).toInt(),
        (Color.green(c) + (255 - Color.green(c)) * f).toInt(),
        (Color.blue(c) + (255 - Color.blue(c)) * f).toInt()
    )

    fun darker(c: Int, f: Float) = Color.rgb(
        (Color.red(c) * (1 - f)).toInt(), (Color.green(c) * (1 - f)).toInt(), (Color.blue(c) * (1 - f)).toInt()
    )

    fun colorOf(color: Int) = if (color in BASE.indices) BASE[color] else Color.WHITE

    @Synchronized
    fun candy(color: Int, kind: Kind, size: Int): Bitmap {
        val key = "$color-$kind-$size"
        cache[key]?.let { return it }
        // Bitmaps may still be on screen, so drop references instead of recycling.
        if (cache.size > 160) cache.clear()
        return render(color, kind, maxOf(size, 4)).also { cache[key] = it }
    }

    private fun shapePath(color: Int, s: Float): Path {
        val p = Path()
        val cx = s / 2
        val cy = s / 2
        when (color) {
            0 -> { // feijão
                p.addOval(RectF(s * 0.12f, s * 0.24f, s * 0.88f, s * 0.76f), Path.Direction.CW)
                val m = Matrix()
                m.setRotate(-35f, cx, cy)
                p.transform(m)
            }
            1 -> { // hexágono arredondado
                for (i in 0 until 6) {
                    val a = Math.toRadians((60.0 * i) + 30.0)
                    val x = cx + (s * 0.40f * cos(a)).toFloat()
                    val y = cy + (s * 0.40f * sin(a)).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            2 -> { // gota
                p.moveTo(cx, s * 0.08f)
                p.cubicTo(cx + s * 0.18f, s * 0.30f, cx + s * 0.38f, s * 0.48f, cx + s * 0.36f, s * 0.64f)
                p.cubicTo(cx + s * 0.33f, s * 0.86f, cx - s * 0.33f, s * 0.86f, cx - s * 0.36f, s * 0.64f)
                p.cubicTo(cx - s * 0.38f, s * 0.48f, cx - s * 0.18f, s * 0.30f, cx, s * 0.08f)
                p.close()
            }
            3 -> p.addRoundRect(RectF(s * 0.14f, s * 0.14f, s * 0.86f, s * 0.86f), s * 0.18f, s * 0.18f, Path.Direction.CW)
            4 -> p.addCircle(cx, cy, s * 0.38f, Path.Direction.CW)
            5 -> { // flor
                for (i in 0 until 5) {
                    val a = Math.toRadians(72.0 * i - 90.0)
                    p.addCircle(cx + (s * 0.2f * cos(a)).toFloat(), cy + (s * 0.2f * sin(a)).toFloat(), s * 0.2f, Path.Direction.CW)
                }
                p.addCircle(cx, cy, s * 0.22f, Path.Direction.CW)
            }
            else -> p.addCircle(cx, cy, s * 0.38f, Path.Direction.CW)
        }
        return p
    }

    private fun paintShape(c: Canvas, path: Path, base: Int, s: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // sombra
        c.save()
        c.translate(s * 0.02f, s * 0.05f)
        paint.color = Color.argb(70, 0, 0, 0)
        c.drawPath(path, paint)
        c.restore()
        // Contorno por baixo do enchimento: a cor fica inteira e o contorno não risca o interior.
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = s * 0.05f
        paint.color = darker(base, 0.45f)
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            s * 0.38f, s * 0.32f, s * 0.6f,
            intArrayOf(lighter(base, 0.55f), base, darker(base, 0.35f)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawPath(path, paint)
        paint.shader = null
        c.save()
        c.clipPath(path)
        paint.shader = LinearGradient(0f, s * 0.14f, 0f, s * 0.42f, Color.argb(171, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawOval(RectF(s * 0.22f, s * 0.14f, s * 0.68f, s * 0.42f), paint)
        c.restore()
        paint.shader = null
        paint.color = Color.argb(230, 255, 255, 255)
        c.drawCircle(s * 0.33f, s * 0.28f, s * 0.04f, paint)
    }

    private fun render(color: Int, kind: Kind, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = size.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (kind) {
            Kind.BOMB -> {
                p.color = Color.argb(70, 0, 0, 0)
                c.drawCircle(s * 0.52f, s * 0.55f, s * 0.4f, p)
                p.shader = RadialGradient(s * 0.38f, s * 0.35f, s * 0.5f, intArrayOf(Color.rgb(140, 90, 60), Color.rgb(85, 45, 25), Color.rgb(45, 20, 10)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(s / 2, s / 2, s * 0.4f, p)
                p.shader = null
                var seed = 7
                for (i in 0 until 26) {
                    seed = (seed * 1103515245 + 12345) and 0x7fffffff
                    val a = (seed % 360) * Math.PI / 180
                    seed = (seed * 1103515245 + 12345) and 0x7fffffff
                    val d = (seed % 1000) / 1000f * s * 0.32f
                    p.color = BASE[i % BASE.size]
                    val x = s / 2 + (d * cos(a)).toFloat()
                    val y = s / 2 + (d * sin(a)).toFloat()
                    c.save()
                    c.rotate((i * 47 % 180).toFloat(), x, y)
                    c.drawRoundRect(RectF(x - s * 0.045f, y - s * 0.016f, x + s * 0.045f, y + s * 0.016f), s * 0.016f, s * 0.016f, p)
                    c.restore()
                }
                p.color = Color.argb(150, 255, 255, 255)
                c.drawOval(RectF(s * 0.26f, s * 0.18f, s * 0.52f, s * 0.32f), p)
            }
            Kind.INGREDIENT -> if (color == 0) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.04f
                p.color = Color.rgb(70, 130, 40)
                val stem = Path()
                stem.moveTo(s * 0.33f, s * 0.55f); stem.quadTo(s * 0.45f, s * 0.2f, s * 0.62f, s * 0.12f)
                stem.moveTo(s * 0.68f, s * 0.58f); stem.quadTo(s * 0.66f, s * 0.3f, s * 0.62f, s * 0.12f)
                c.drawPath(stem, p)
                p.style = Paint.Style.FILL
                for ((x, y) in listOf(s * 0.32f to s * 0.64f, s * 0.68f to s * 0.66f)) {
                    p.shader = RadialGradient(x - s * 0.06f, y - s * 0.06f, s * 0.2f, intArrayOf(Color.rgb(255, 120, 120), Color.rgb(200, 0, 20), Color.rgb(110, 0, 10)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
                    c.drawCircle(x, y, s * 0.18f, p)
                    p.shader = null
                    p.color = Color.argb(200, 255, 255, 255)
                    c.drawCircle(x - s * 0.06f, y - s * 0.07f, s * 0.035f, p)
                }
                p.color = Color.rgb(90, 170, 50)
                c.drawOval(RectF(s * 0.6f, s * 0.08f, s * 0.82f, s * 0.18f), p)
            } else {
                p.shader = RadialGradient(s * 0.4f, s * 0.5f, s * 0.4f, intArrayOf(Color.rgb(220, 160, 100), Color.rgb(160, 95, 40), Color.rgb(95, 55, 20)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
                c.drawOval(RectF(s * 0.2f, s * 0.3f, s * 0.8f, s * 0.9f), p)
                p.shader = LinearGradient(0f, s * 0.15f, 0f, s * 0.45f, Color.rgb(140, 90, 50), Color.rgb(90, 55, 25), Shader.TileMode.CLAMP)
                c.drawRoundRect(RectF(s * 0.16f, s * 0.2f, s * 0.84f, s * 0.44f), s * 0.12f, s * 0.12f, p)
                p.shader = null
                p.color = Color.rgb(90, 55, 25)
                c.drawRect(s * 0.47f, s * 0.08f, s * 0.53f, s * 0.22f, p)
                p.color = Color.argb(120, 255, 255, 255)
                c.drawOval(RectF(s * 0.3f, s * 0.5f, s * 0.45f, s * 0.68f), p)
            }
            Kind.WRAPPED -> {
                val base = colorOf(color)
                p.color = lighter(base, 0.25f)
                val w = Path()
                w.moveTo(s * 0.22f, s * 0.5f); w.lineTo(s * 0.02f, s * 0.3f); w.lineTo(s * 0.02f, s * 0.7f); w.close()
                w.moveTo(s * 0.78f, s * 0.5f); w.lineTo(s * 0.98f, s * 0.3f); w.lineTo(s * 0.98f, s * 0.7f); w.close()
                c.drawPath(w, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.025f
                p.color = darker(base, 0.45f)
                c.drawPath(w, p)
                p.style = Paint.Style.FILL
                val body = Path()
                body.addRoundRect(RectF(s * 0.2f, s * 0.2f, s * 0.8f, s * 0.8f), s * 0.24f, s * 0.24f, Path.Direction.CW)
                paintShape(c, body, base, s)
                p.style = Paint.Style.STROKE
                p.strokeWidth = s * 0.05f
                p.color = Color.argb(200, 255, 255, 255)
                c.drawRoundRect(RectF(s * 0.29f, s * 0.29f, s * 0.71f, s * 0.71f), s * 0.16f, s * 0.16f, p)
            }
            else -> {
                val path = shapePath(color, s)
                paintShape(c, path, colorOf(color), s)
                if (kind == Kind.STRIPED_H || kind == Kind.STRIPED_V) {
                    c.save()
                    c.clipPath(path)
                    p.color = Color.argb(224, 255, 255, 255)
                    for (k in 0 until 4) {
                        val o = s * (0.2f + k * 0.18f)
                        if (kind == Kind.STRIPED_H) c.drawRect(0f, o - s * 0.035f, s, o + s * 0.035f, p) else c.drawRect(o - s * 0.035f, 0f, o + s * 0.035f, s, p)
                    }
                    c.restore()
                }
            }
        }
        return bmp
    }
}
