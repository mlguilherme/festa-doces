package pt.mlguilherme.festadoces

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

private fun View.dpf(v: Float) = v * resources.displayMetrics.density

private fun starPath(path: Path, x: Float, y: Float, r: Float) {
    path.reset()
    for (i in 0 until 10) {
        val a = Math.toRadians(-90.0 + i * 36.0)
        val rad = if (i % 2 == 0) r else r * 0.45f
        val px = x + (rad * cos(a)).toFloat()
        val py = y + (rad * sin(a)).toFloat()
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
}

private fun outlinedText(c: Canvas, p: Paint, s: String, x: Float, y: Float, size: Float, fill: Int, stroke: Int) {
    p.textSize = size
    p.style = Paint.Style.STROKE
    p.strokeWidth = size * 0.16f
    p.color = stroke
    c.drawText(s, x, y, p)
    p.style = Paint.Style.FILL
    p.color = fill
    c.drawText(s, x, y, p)
}

class MapView(context: Context, private val prog: Progress) : View(context) {
    var onLevel: ((Int) -> Unit)? = null

    private val spacing = dpf(105f)
    private val radius = dpf(27f)
    private val pad = dpf(260f)
    private val scroller = OverScroller(context)
    private var camY = 0f
    private var pendingFocus = -1
    private var time = 0f
    private var last = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private val rect = RectF()

    private val worldH get() = LevelGen.MAX_LEVEL * spacing + pad * 2
    private val maxCam get() = maxOf(0f, worldH - height)
    private val timedCache = HashMap<Int, Boolean>()

    private fun timedLevel(n: Int) = timedCache.getOrPut(n) { LevelGen.create(n).timeLimit > 0 }

    private fun worldY(n: Int) = worldH - pad - (n - 0.5f) * spacing
    private fun nodeX(n: Int) = width / 2f + sin(n * 0.85f) * width * 0.27f

    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            camY = (camY + dy).coerceIn(0f, maxCam)
            invalidate()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            scroller.fling(0, camY.toInt(), 0, -vy.toInt(), 0, 0, 0, maxCam.toInt())
            invalidate()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val wy = e.y + camY
            val n = ((worldH - pad - wy) / spacing + 0.5f).toInt()
            for (k in n - 1..n + 1) {
                if (k !in 1..LevelGen.MAX_LEVEL) continue
                val dx = e.x - nodeX(k)
                val dy = wy - worldY(k)
                if (dx * dx + dy * dy < radius * radius * 2.2f && k <= prog.unlocked) {
                    onLevel?.invoke(k)
                    return true
                }
            }
            return false
        }
    })

    fun focus(level: Int) {
        if (height == 0) {
            pendingFocus = level
            return
        }
        camY = (worldY(level) - height * 0.6f).coerceIn(0f, maxCam)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (pendingFocus > 0) {
            val l = pendingFocus
            pendingFocus = -1
            focus(l)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = detector.onTouchEvent(event) || true

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        if (last != 0L) time += minOf(0.05f, (now - last) / 1e9f)
        last = now
        if (scroller.computeScrollOffset()) camY = scroller.currY.toFloat().coerceIn(0f, maxCam)
        val w = width.toFloat()
        val h = height.toFloat()
        val unlocked = prog.unlocked

        val nTop = ((worldH - pad - camY) / spacing + 1).toInt().coerceIn(1, LevelGen.MAX_LEVEL)
        val nBot = ((worldH - pad - camY - h) / spacing - 1).toInt().coerceIn(1, LevelGen.MAX_LEVEL)

        // fundo por episódio
        val epTop = LevelGen.episode(nTop)
        val epBot = LevelGen.episode(nBot)
        for (ep in epBot..epTop) {
            val first = ep * LevelGen.EPISODE + 1
            val lastL = first + LevelGen.EPISODE - 1
            val yBottom = if (ep == 0) h + 10 else worldY(first) + spacing / 2 - camY
            val yTop = if (lastL >= LevelGen.MAX_LEVEL) -10f else worldY(lastL) - spacing / 2 - camY
            val (ca, cb) = themeColors(first)
            paint.shader = LinearGradient(0f, yTop, 0f, yBottom, cb, ca, Shader.TileMode.CLAMP)
            c.drawRect(0f, yTop, w, yBottom, paint)
            paint.shader = null
            val r = Random(ep)
            repeat(8) {
                paint.color = Color.argb(25 + r.nextInt(25), 255, 255, 255)
                c.drawCircle(r.nextFloat() * w, yTop + r.nextFloat() * (yBottom - yTop), w * (0.04f + r.nextFloat() * 0.1f), paint)
            }
        }

        // decorações
        val deco = (radius * 1.3f).toInt()
        for (n in nBot..nTop) {
            if (n % 2 != 0) continue
            val r = Random(n * 13)
            val side = if (sin(n * 0.85f) > 0) -1 else 1
            val x = w / 2 + side * w * (0.3f + r.nextFloat() * 0.12f)
            val y = worldY(n) - camY + (r.nextFloat() - 0.5f) * spacing
            bmpPaint.alpha = 200
            rect.set(x - deco / 2f, y - deco / 2f, x + deco / 2f, y + deco / 2f)
            c.drawBitmap(Art.candy(r.nextInt(6), if (r.nextInt(5) == 0) Kind.WRAPPED else Kind.NORMAL, deco), null, rect, bmpPaint)
        }
        bmpPaint.alpha = 255

        // caminho
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (n in nBot until nTop) {
            val x1 = nodeX(n); val y1 = worldY(n) - camY
            val x2 = nodeX(n + 1); val y2 = worldY(n + 1) - camY
            paint.strokeWidth = radius * 0.7f
            paint.color = Color.argb(140, 255, 255, 255)
            c.drawLine(x1, y1, x2, y2, paint)
            paint.strokeWidth = radius * 0.22f
            paint.color = if (n < unlocked) Color.rgb(255, 120, 190) else Color.argb(120, 150, 120, 160)
            c.drawLine(x1, y1, x2, y2, paint)
        }
        paint.style = Paint.Style.FILL

        // faixas de episódio
        for (ep in epBot..epTop) {
            val first = ep * LevelGen.EPISODE + 1
            val y = worldY(first) + spacing * 0.5f - camY
            if (y < -50 || y > h + 50) continue
            rect.set(w * 0.12f, y - radius * 0.55f, w * 0.88f, y + radius * 0.55f)
            paint.color = Color.argb(90, 0, 0, 0)
            c.drawRoundRect(rect.left, rect.top + 6, rect.right, rect.bottom + 6, radius, radius, paint)
            paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, Color.rgb(255, 120, 190), Color.rgb(200, 40, 140), Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null
            outlinedText(c, text, "Episódio ${ep + 1}: ${LevelGen.episodeName(ep)}", w / 2, y + radius * 0.2f, radius * 0.55f, Color.WHITE, Color.rgb(120, 20, 90))
        }

        // nós
        for (n in nBot..nTop) {
            val x = nodeX(n)
            val y = worldY(n) - camY
            val stars = prog.stars(n)
            val current = n == unlocked
            val rad = if (current) radius * (1.1f + 0.06f * sin(time * 5f)) else radius
            paint.color = Color.argb(90, 0, 0, 0)
            c.drawCircle(x, y + rad * 0.15f, rad, paint)
            val (ca, cb) = when {
                current -> Color.rgb(255, 230, 90) to Color.rgb(255, 150, 0)
                n < unlocked -> Color.rgb(255, 150, 210) to Color.rgb(210, 40, 140)
                else -> Color.rgb(190, 180, 200) to Color.rgb(120, 110, 140)
            }
            paint.shader = RadialGradient(x - rad * 0.3f, y - rad * 0.4f, rad * 1.4f, ca, cb, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, rad, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = rad * 0.12f
            paint.color = Color.WHITE
            c.drawCircle(x, y, rad * 0.94f, paint)
            paint.style = Paint.Style.FILL
            outlinedText(c, text, "$n", x, y + rad * 0.22f, rad * (if (n >= 1000) 0.5f else 0.62f), Color.WHITE, Color.argb(200, 90, 20, 70))
            if (timedLevel(n)) {
                text.textSize = rad * 0.7f
                c.drawText("⏱", x + rad * 0.95f, y + rad * 0.95f, text)
            }
            if (stars > 0) {
                for (k in 0 until 3) {
                    starPath(path, x + (k - 1) * rad * 0.62f, y - rad * 1.12f - (if (k == 1) rad * 0.12f else 0f), rad * 0.3f)
                    paint.color = if (k < stars) Color.rgb(255, 205, 40) else Color.argb(160, 120, 100, 130)
                    c.drawPath(path, paint)
                }
            }
            if (current) {
                val py = y - rad * 2.2f - abs(sin(time * 3f)) * rad * 0.4f
                path.reset()
                path.moveTo(x, py + rad * 0.9f)
                path.lineTo(x - rad * 0.45f, py + rad * 0.2f)
                path.lineTo(x + rad * 0.45f, py + rad * 0.2f)
                path.close()
                paint.color = Color.rgb(230, 30, 120)
                c.drawPath(path, paint)
                c.drawCircle(x, py, rad * 0.55f, paint)
                paint.color = Color.WHITE
                c.drawCircle(x, py, rad * 0.28f, paint)
            }
        }
        postInvalidateOnAnimation()
    }
}

class TitleView(context: Context) : View(context) {
    private class Fly(var x: Float, var y: Float, val speed: Float, val color: Int, val kind: Kind, val size: Float, var rot: Float, val spin: Float)

    private val flies = ArrayList<Fly>()
    private val rnd = Random(5)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private var last = 0L
    private var time = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        flies.clear()
        repeat(22) {
            val k = when (rnd.nextInt(8)) {
                0 -> Kind.WRAPPED
                1 -> Kind.STRIPED_H
                2 -> Kind.BOMB
                else -> Kind.NORMAL
            }
            flies.add(Fly(rnd.nextFloat() * w, rnd.nextFloat() * h, h * (0.04f + rnd.nextFloat() * 0.08f), if (k == Kind.BOMB) -1 else rnd.nextInt(6), k, w * (0.1f + rnd.nextFloat() * 0.1f), rnd.nextFloat() * 360, (rnd.nextFloat() - 0.5f) * 60))
        }
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0f else minOf(0.05f, (now - last) / 1e9f)
        last = now
        time += dt
        val w = width.toFloat()
        val h = height.toFloat()
        paint.shader = LinearGradient(0f, 0f, 0f, h, Color.rgb(255, 140, 200), Color.rgb(110, 40, 170), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        for (f in flies) {
            f.y -= f.speed * dt
            f.rot += f.spin * dt
            if (f.y < -f.size) {
                f.y = h + f.size
                f.x = rnd.nextFloat() * w
            }
            c.save()
            c.rotate(f.rot, f.x, f.y)
            rect.set(f.x - f.size / 2, f.y - f.size / 2, f.x + f.size / 2, f.y + f.size / 2)
            bmpPaint.alpha = 210
            c.drawBitmap(Art.candy(f.color, f.kind, f.size.toInt()), null, rect, bmpPaint)
            c.restore()
        }
        val s = 1f + 0.03f * sin(time * 2.5f)
        c.save()
        c.scale(s, s, w / 2, h * 0.26f)
        c.rotate(-4f, w / 2, h * 0.26f)
        outlinedText(c, text, "Festa", w / 2, h * 0.22f, w * 0.22f, Color.rgb(255, 235, 90), Color.rgb(150, 20, 110))
        outlinedText(c, text, "dos Doces", w / 2, h * 0.33f, w * 0.17f, Color.WHITE, Color.rgb(150, 20, 110))
        c.restore()
        postInvalidateOnAnimation()
    }
}

class WheelView(context: Context, private val labels: List<String>, private val sound: Sound) : View(context) {
    private var angle = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val path = Path()
    var spinning = false
        private set

    fun spin(target: Int, done: () -> Unit) {
        if (spinning) return
        spinning = true
        val seg = 360f / labels.size
        val norm = ((-(target + 0.5f) * seg) % 360f + 360f) % 360f
        val end = angle - angle % 360f + 360f * 6 + norm
        var lastSeg = floor(angle / seg).toInt()
        ValueAnimator.ofFloat(angle, end).apply {
            duration = 4200
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener {
                angle = it.animatedValue as Float
                val s = floor(angle / seg).toInt()
                if (s != lastSeg) {
                    lastSeg = s
                    sound.play(Sfx.TICK, vol = 0.5f)
                }
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    spinning = false
                    done()
                }
            })
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = minOf(w, h) / 2 * 0.86f
        val cx = w / 2
        val cy = h / 2 + r * 0.06f
        val seg = 360f / labels.size
        paint.color = Color.argb(90, 0, 0, 0)
        c.drawCircle(cx, cy + r * 0.05f, r * 1.06f, paint)
        paint.color = Color.rgb(255, 200, 60)
        c.drawCircle(cx, cy, r * 1.06f, paint)
        rect.set(cx - r, cy - r, cx + r, cy + r)
        val colors = intArrayOf(Color.rgb(255, 90, 160), Color.rgb(255, 240, 250), Color.rgb(140, 80, 230), Color.rgb(255, 250, 220))
        for (i in labels.indices) {
            paint.color = colors[i % colors.size]
            c.drawArc(rect, -90f + angle + i * seg, seg, true, paint)
        }
        for (i in labels.indices) {
            c.save()
            c.rotate(angle + (i + 0.5f) * seg, cx, cy)
            text.textSize = r * 0.17f
            text.color = if (i % 2 == 0) Color.WHITE else Color.rgb(120, 30, 110)
            c.drawText(labels[i], cx, cy - r * 0.62f, text)
            c.restore()
        }
        for (i in 0 until labels.size * 2) {
            val a = Math.toRadians((angle + i * seg / 2 - 90).toDouble())
            paint.color = Color.WHITE
            c.drawCircle(cx + (r * 1.0f * cos(a)).toFloat(), cy + (r * 1.0f * sin(a)).toFloat(), r * 0.025f, paint)
        }
        paint.shader = RadialGradient(cx - r * 0.05f, cy - r * 0.05f, r * 0.2f, Color.rgb(255, 240, 150), Color.rgb(230, 120, 0), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 0.16f, paint)
        paint.shader = null
        path.reset()
        path.moveTo(cx, cy - r * 0.82f)
        path.lineTo(cx - r * 0.12f, cy - r * 1.14f)
        path.lineTo(cx + r * 0.12f, cy - r * 1.14f)
        path.close()
        paint.color = Color.rgb(220, 20, 90)
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.02f
        paint.color = Color.WHITE
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
    }
}
