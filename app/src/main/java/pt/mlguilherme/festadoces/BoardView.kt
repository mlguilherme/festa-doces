package pt.mlguilherme.festadoces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

fun fmt(n: Int): String = String.format(Locale("pt", "PT"), "%,d", n)

fun themeColors(level: Int): Pair<Int, Int> {
    val h = (LevelGen.episode(level) * 47f + 300f) % 360f
    return Color.HSVToColor(floatArrayOf(h, 0.35f, 1f)) to Color.HSVToColor(floatArrayOf((h + 40f) % 360f, 0.55f, 0.78f))
}

class BoardView(
    context: Context,
    val def: LevelDef,
    private val sound: Sound,
    private val prog: Progress
) : View(context) {

    interface Listener {
        fun onWon(stars: Int, score: Int)
        fun onGoal()
        fun onLost()
        fun onPauseTap()
        fun onBoosterTap(b: Booster)
        fun onBoosterUsed(b: Booster)
    }

    private class Dying(val bmp: Bitmap?, val x: Float, val y: Float) {
        var t = 0f
    }

    private class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, val max: Float, val color: Int, val size: Float, val star: Boolean) {
        var t = 0f
    }

    private class Fx(val kind: Int, val r: Int, val c: Int, val r2: Int, val c2: Int, val dur: Float, val seed: Int) {
        var t = 0f
    }

    private class FloatText(val x: Float, var y: Float, val text: String, val color: Int) {
        var t = 0f
    }

    var listener: Listener? = null
    var paused = false
    val engine = Engine(def)

    private val rnd = Random(System.nanoTime())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val path = Path()

    private var cell = 0f
    private var boardL = 0f
    private var boardT = 0f
    private var bsize = 1
    private var hudH = 0f
    private var bg: Bitmap? = null
    private val pauseRect = RectF()
    private val boosterRects = LinkedHashMap<Booster, RectF>()

    private var selected = -1
    private var downX = 0f
    private var downY = 0f
    private var swiped = false
    private var hammerMode = false

    private val dying = ArrayList<Dying>()
    private val particles = ArrayList<Particle>()
    private val fx = ArrayList<Fx>()
    private val floats = ArrayList<FloatText>()
    private var comboText = ""
    private var comboT = 9f
    private var shake = 0f

    private var lastNanos = 0L
    private var time = 0f
    private var waitTimer = 0.4f
    private var idleTime = 0f
    private var hint: Pair<Int, Int>? = null
    private var wasFinale = false
    private var displayScore = 0f
    private var lastSecond = -1
    private var timeUpShown = false

    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    // ---------------- layout ----------------

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val pad = w * 0.025f
        hudH = minOf(h * 0.16f, w * 0.36f)
        val botH = minOf(h * 0.11f, w * 0.2f)
        val top = hudH + pad * 2
        val bottom = h - botH - pad
        cell = minOf((w - pad * 2) / def.cols, (bottom - top) / def.rows)
        boardL = (w - cell * def.cols) / 2
        boardT = top + ((bottom - top) - cell * def.rows) / 2
        bsize = (cell * 0.94f).toInt()

        val bsz = botH * 0.8f
        val cy = h - botH / 2 - pad / 2
        pauseRect.set(pad * 2, cy - bsz / 2, pad * 2 + bsz, cy + bsz / 2)
        boosterRects.clear()
        val n = Booster.values().size
        val gap = (w - pad * 4 - bsz * (n + 1)) / n
        Booster.values().forEachIndexed { i, b ->
            val l = pauseRect.right + gap + i * (bsz + gap)
            boosterRects[b] = RectF(l, cy - bsz / 2, l + bsz, cy + bsz / 2)
        }

        if (w > 0 && h > 0) {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            val c = Canvas(bmp)
            val (top0, bot0) = themeColors(def.number)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top0, bot0, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            p.shader = null
            val r = Random(def.number)
            repeat(28) {
                p.color = Color.argb(18 + r.nextInt(30), 255, 255, 255)
                c.drawCircle(r.nextFloat() * w, r.nextFloat() * h, w * (0.02f + r.nextFloat() * 0.12f), p)
            }
            bg = bmp
        }
    }

    private fun cx(c: Float) = boardL + (c + 0.5f) * cell
    private fun cy(r: Float) = boardT + (r + 0.5f) * cell

    // ---------------- loop ----------------

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0.016f else minOf(0.05f, (now - lastNanos) / 1e9f)
        lastNanos = now
        if (!paused) update(dt)

        bg?.let { c.drawBitmap(it, 0f, 0f, null) }
        c.save()
        if (shake > 0f) c.translate((rnd.nextFloat() - 0.5f) * shake, (rnd.nextFloat() - 0.5f) * shake)
        drawBoard(c)
        c.restore()
        drawHud(c)
        drawBottom(c)
        if (comboT < 1.4f) {
            val k = comboT / 1.4f
            val s = if (comboT < 0.2f) 0.5f + comboT * 3f else 1.1f
            c.save()
            c.scale(s, s, width / 2f, height * 0.45f)
            text.alpha = ((1 - k * k) * 255).toInt()
            outlined(c, comboText, width / 2f, height * 0.45f - k * cell, cell * 0.9f, Color.rgb(255, 235, 80), Color.rgb(160, 30, 110))
            text.alpha = 255
            c.restore()
        }
        if (hammerMode) {
            outlined(c, "Toca num doce para o esmagar", width / 2f, boardT - cell * 0.15f, cell * 0.38f, Color.WHITE, Color.rgb(120, 30, 100))
        } else if (engine.freeSwitch) {
            outlined(c, "Troca livre ativa", width / 2f, boardT - cell * 0.15f, cell * 0.38f, Color.WHITE, Color.rgb(30, 90, 140))
        } else if (engine.playOn && !engine.finale) {
            outlined(c, "✓ Objetivo cumprido — joga por mais pontos!", width / 2f, boardT - cell * 0.15f, cell * 0.32f, Color.WHITE, Color.rgb(40, 140, 60))
        }
        postInvalidateOnAnimation()
    }

    private fun update(dt: Float) {
        time += dt
        var moving = false
        for (i in engine.cells.indices) {
            val k = engine.cells[i].candy ?: continue
            val r = (i / def.cols).toFloat()
            val col = (i % def.cols).toFloat()
            if (k.vr < r) {
                k.vel += 45f * dt
                k.vr += k.vel * dt
                if (k.vr >= r) {
                    k.vr = r; k.vel = 0f
                } else moving = true
            } else if (k.vr > r) {
                k.vr = maxOf(r, k.vr - 9f * dt)
                k.vel = 0f
                moving = true
            }
            if (k.vc != col) {
                val d = col - k.vc
                val st = 9f * dt
                k.vc = if (abs(d) <= st) col else k.vc + st * Math.signum(d)
                moving = true
            }
            if (k.scale < 1f) k.scale = minOf(1f, k.scale + dt * 5f)
        }
        dying.forEach { it.t += dt }
        dying.removeAll { it.t > 0.3f }
        for (p in particles) {
            p.t += dt
            p.vy += cell * 9f * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
        }
        particles.removeAll { it.t > it.max }
        fx.forEach { it.t += dt }
        fx.removeAll { it.t > it.dur }
        for (f in floats) {
            f.t += dt
            f.y -= cell * 0.9f * dt
        }
        floats.removeAll { it.t > 1.1f }
        comboT += dt
        shake = maxOf(0f, shake - dt * 40f)
        waitTimer -= dt
        displayScore += (engine.score - displayScore) * minOf(1f, dt * 6f)

        if (engine.timed) {
            engine.tick(dt)
            val sec = kotlin.math.ceil(engine.timeLeft).toInt()
            if (sec != lastSecond) {
                if (sec in 1..5 && !engine.finale) sound.play(Sfx.TICK, 1.3f)
                lastSecond = sec
            }
            if (sec == 0 && !timeUpShown && !engine.finale) {
                timeUpShown = true
                combo("Tempo esgotado!")
            } else if (sec > 0) timeUpShown = false
        }

        if (engine.busy && !moving && waitTimer <= 0f) handle(engine.step())
        if (engine.finale && !wasFinale) {
            wasFinale = true
            combo("Festa Final!")
            sound.play(Sfx.FANFARE)
        }
        if (engine.idle) {
            idleTime += dt
            if (idleTime > 5f && hint == null) hint = engine.findMove()
        }
    }

    private fun combo(s: String) {
        comboText = s
        comboT = 0f
    }

    @Suppress("DEPRECATION")
    private fun vibrate(ms: Long) {
        if (!prog.vibrate) return
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        else v.vibrate(ms)
    }

    private fun burst(x: Float, y: Float, color: Int, n: Int, stars: Boolean) {
        repeat(n) {
            val a = rnd.nextFloat() * 6.283f
            val sp = cell * (1.5f + rnd.nextFloat() * 4f)
            particles.add(Particle(x, y, cos(a) * sp, sin(a) * sp - cell * 2f, 0.45f + rnd.nextFloat() * 0.4f, color, cell * (0.05f + rnd.nextFloat() * 0.07f), stars && rnd.nextBoolean()))
        }
    }

    private val words = listOf("Doce!", "Delicioso!", "Fantástico!", "Divinal!", "Espetacular!")

    private fun handle(ev: Ev) {
        when (ev.type) {
            EvType.INVALID -> sound.play(Sfx.INVALID, vol = 0.7f)
            EvType.CLEAR -> {
                for (d in ev.dead) {
                    val x = cx(d.c.toFloat())
                    val y = cy(d.r.toFloat())
                    when {
                        d.color >= 0 -> {
                            dying.add(Dying(Art.candy(d.color, d.kind, bsize), x, y))
                            burst(x, y, Art.colorOf(d.color), 7, d.kind != Kind.NORMAL)
                        }
                        d.color == Engine.DEAD_BOMB -> {
                            dying.add(Dying(Art.candy(-1, Kind.BOMB, bsize), x, y))
                            for (col in Art.BASE) burst(x, y, col, 3, true)
                        }
                        d.color == Engine.DEAD_FROSTING -> burst(x, y, Color.rgb(255, 240, 250), 10, false)
                        d.color == Engine.DEAD_CHOCOLATE -> burst(x, y, Color.rgb(110, 60, 30), 10, false)
                        d.color == Engine.DEAD_INGREDIENT -> burst(x, y, Color.rgb(255, 215, 0), 18, true)
                    }
                }
                ev.beams.forEach { fx.add(Fx(0, it.r, it.c, if (it.horizontal) 1 else 0, 0, 0.35f, 0)) }
                ev.rings.forEach { fx.add(Fx(1, it.r, it.c, it.radius, 0, 0.4f, 0)) }
                ev.bolts.forEach { fx.add(Fx(2, it.r1, it.c1, it.r2, it.c2, 0.45f, rnd.nextInt())) }
                for (f in ev.floats) {
                    floats.add(FloatText(cx(f.c), cy(f.r), fmt(f.points), if (f.color >= 0) Art.colorOf(f.color) else Color.rgb(255, 120, 200)))
                }
                when {
                    ev.bolts.isNotEmpty() -> sound.play(Sfx.BOMB)
                    ev.rings.isNotEmpty() -> sound.play(Sfx.WRAPPED)
                    ev.beams.isNotEmpty() -> sound.play(Sfx.STRIPED)
                    ev.collected > 0 -> {}
                    else -> sound.play(Sfx.POP, 1f + 0.09f * minOf(ev.cascade - 1, 9))
                }
                if (ev.collected > 0) sound.play(Sfx.COLLECT)
                if (ev.timeBonus > 0) {
                    sound.play(Sfx.COLLECT, 1.3f)
                    floats.add(FloatText(width / 2f, boardT + cell, "+${ev.timeBonus} s", Color.rgb(40, 170, 80)))
                }
                if (ev.created > 0) sound.play(Sfx.SPECIAL, vol = 0.8f)
                if (!engine.finale) {
                    if (ev.big) combo("Incrível!")
                    else if (ev.cascade >= 3) combo(words[minOf(ev.cascade - 3, words.size - 1)])
                }
                if (ev.big) {
                    shake = cell * 0.35f; vibrate(60)
                } else if (ev.rings.isNotEmpty() || ev.beams.isNotEmpty()) {
                    shake = cell * 0.15f; vibrate(25)
                }
                waitTimer = 0.17f
            }
            EvType.SHUFFLE -> {
                combo("A baralhar…")
                sound.play(Sfx.SWAP)
                waitTimer = 0.7f
            }
            EvType.SPREAD -> {
                sound.play(Sfx.CHOC)
                ev.dead.forEach { burst(cx(it.c.toFloat()), cy(it.r.toFloat()), Color.rgb(110, 60, 30), 8, false) }
                waitTimer = 0.3f
            }
            EvType.CONVERT -> {
                sound.play(Sfx.SPECIAL, 1.2f, 0.6f)
                for (f in ev.floats) {
                    floats.add(FloatText(cx(f.c), cy(f.r), fmt(f.points), Art.colorOf(f.color)))
                    burst(cx(f.c), cy(f.r), Color.WHITE, 6, true)
                }
                waitTimer = 0.1f
            }
            EvType.GOAL -> {
                combo("Objetivo cumprido!")
                sound.play(Sfx.STAR)
                burst(width / 2f, height * 0.45f, Color.rgb(255, 215, 0), 30, true)
                postDelayed({ if (isAttachedToWindow) listener?.onGoal() }, 900)
            }
            EvType.WON -> {
                sound.play(Sfx.WIN)
                val stars = engine.stars()
                val score = engine.score
                postDelayed({ if (isAttachedToWindow) listener?.onWon(stars, score) }, 700)
            }
            EvType.LOST -> {
                sound.play(Sfx.LOSE)
                postDelayed({ if (isAttachedToWindow) listener?.onLost() }, 600)
            }
            EvType.IDLE -> {
                idleTime = 0f
                hint = null
            }
            EvType.FALL -> {}
        }
    }

    fun continueWithMoves(n: Int) {
        if (engine.timed) {
            engine.addTime(15)
            floats.add(FloatText(width / 2f, boardT + cell, "+15 segundos", Color.rgb(40, 170, 80)))
            return
        }
        engine.addMoves(n)
        floats.add(FloatText(width / 2f, boardT + cell, "+$n jogadas", Color.rgb(120, 255, 140)))
    }

    /** Called by the activity once it has confirmed the player owns the booster. */
    fun activate(b: Booster) {
        when (b) {
            Booster.HAMMER -> {
                hammerMode = !hammerMode
                engine.freeSwitch = false
            }
            Booster.SWITCH -> if (engine.idle) {
                engine.freeSwitch = !engine.freeSwitch
                hammerMode = false
            }
            Booster.MOVES -> {
                continueWithMoves(5)
                sound.play(Sfx.SPECIAL)
                listener?.onBoosterUsed(b)
            }
        }
        sound.play(Sfx.CLICK)
    }

    // ---------------- input ----------------

    private fun cellAt(x: Float, y: Float): Int {
        val c = ((x - boardL) / cell).toInt()
        val r = ((y - boardT) / cell).toInt()
        if (x < boardL || y < boardT || r !in 0 until def.rows || c !in 0 until def.cols) return -1
        return if (engine.cells[r * def.cols + c].hole) -1 else r * def.cols + c
    }

    private fun adjacent(a: Int, b: Int) =
        abs(a / def.cols - b / def.cols) + abs(a % def.cols - b % def.cols) == 1

    private fun doSwap(a: Int, b: Int) {
        val free = engine.freeSwitch
        if (engine.trySwap(a, b)) {
            sound.play(Sfx.SWAP, vol = 0.6f)
            hint = null
            idleTime = 0f
            if (free && !engine.freeSwitch) listener?.onBoosterUsed(Booster.SWITCH)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (paused) return true
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                swiped = false
                if (pauseRect.contains(x, y)) {
                    sound.play(Sfx.CLICK)
                    listener?.onPauseTap()
                    return true
                }
                for ((b, r) in boosterRects) if (r.contains(x, y)) {
                    if (engine.idle) listener?.onBoosterTap(b)
                    return true
                }
                val i = cellAt(x, y)
                idleTime = 0f
                hint = null
                if (i < 0) {
                    selected = -1
                    return true
                }
                if (hammerMode) {
                    val ev = engine.hammer(i)
                    if (ev != null) {
                        hammerMode = false
                        handle(ev)
                        listener?.onBoosterUsed(Booster.HAMMER)
                    }
                    return true
                }
                if (!engine.idle) return true
                if (selected >= 0 && adjacent(selected, i)) {
                    doSwap(selected, i)
                    selected = -1
                    swiped = true
                    return true
                }
                selected = i
            }
            MotionEvent.ACTION_MOVE -> {
                if (swiped || selected < 0 || !engine.idle) return true
                val dx = x - downX
                val dy = y - downY
                if (maxOf(abs(dx), abs(dy)) > cell * 0.35f) {
                    val r = selected / def.cols
                    val c = selected % def.cols
                    val (r2, c2) = if (abs(dx) > abs(dy)) r to c + (if (dx > 0) 1 else -1) else r + (if (dy > 0) 1 else -1) to c
                    swiped = true
                    if (r2 in 0 until def.rows && c2 in 0 until def.cols) {
                        doSwap(selected, r2 * def.cols + c2)
                    }
                    selected = -1
                }
            }
        }
        return true
    }

    // ---------------- drawing ----------------

    private fun outlined(c: Canvas, s: String, x: Float, y: Float, size: Float, fill: Int, stroke: Int) {
        val a = text.alpha
        text.textSize = size
        text.style = Paint.Style.STROKE
        text.strokeWidth = size * 0.16f
        text.color = stroke
        text.alpha = a
        c.drawText(s, x, y, text)
        text.style = Paint.Style.FILL
        text.color = fill
        text.alpha = a
        c.drawText(s, x, y, text)
    }

    private fun drawBoard(c: Canvas) {
        val cols = def.cols
        val cells = engine.cells
        val rr = cell * 0.18f
        paint.color = Color.argb(230, 255, 255, 255)
        for (i in cells.indices) {
            if (cells[i].hole) continue
            val x = boardL + (i % cols) * cell
            val y = boardT + (i / cols) * cell
            rect.set(x - cell * 0.07f, y - cell * 0.07f, x + cell * 1.07f, y + cell * 1.07f)
            c.drawRoundRect(rect, rr, rr, paint)
        }
        for (i in cells.indices) {
            if (cells[i].hole) continue
            val r = i / cols
            val col = i % cols
            val x = boardL + col * cell
            val y = boardT + r * cell
            paint.color = if ((r + col) % 2 == 0) Color.argb(215, 205, 190, 245) else Color.argb(215, 186, 168, 236)
            rect.set(x, y, x + cell, y + cell)
            c.drawRect(rect, paint)
            if (i == selected) {
                paint.color = Color.argb(170, 255, 255, 255)
                rect.inset(cell * 0.04f, cell * 0.04f)
                c.drawRoundRect(rect, rr, rr, paint)
            }
            val j = cells[i].jelly
            if (j > 0) {
                rect.set(x + cell * 0.05f, y + cell * 0.05f, x + cell * 0.95f, y + cell * 0.95f)
                paint.color = if (j == 1) Color.argb(190, 255, 110, 195) else Color.argb(230, 200, 30, 160)
                c.drawRoundRect(rect, rr, rr, paint)
                paint.color = Color.argb(110, 255, 255, 255)
                rect.set(x + cell * 0.14f, y + cell * 0.12f, x + cell * 0.6f, y + cell * 0.24f)
                c.drawRoundRect(rect, rr, rr, paint)
            }
        }
        if (def.mode == Mode.INGREDIENTS) {
            paint.color = Color.rgb(120, 230, 120)
            for (col in 0 until cols) {
                var r = -1
                for (rr2 in 0 until def.rows) if (!cells[rr2 * cols + col].hole) r = rr2
                if (r < 0) continue
                val x = boardL + (col + 0.5f) * cell
                val y = boardT + (r + 1) * cell + cell * 0.08f
                path.reset()
                path.moveTo(x - cell * 0.18f, y)
                path.lineTo(x + cell * 0.18f, y)
                path.lineTo(x, y + cell * 0.2f)
                path.close()
                c.drawPath(path, paint)
            }
        }

        c.save()
        c.clipRect(0f, boardT, width.toFloat(), boardT + def.rows * cell)
        val hp = hint
        for (i in cells.indices) {
            val k = cells[i].candy ?: continue
            var s = k.scale
            if (hp != null && (i == hp.first || i == hp.second)) s *= 1f + 0.1f * sin(time * 9f)
            if (i == selected) s *= 1.1f
            if (k.armed) s *= 1.08f + 0.12f * sin(time * 25f)
            val x = cx(k.vc)
            val y = cy(k.vr)
            val half = bsize * s / 2
            if (k.kind == Kind.BOMB) {
                c.save()
                c.rotate(time * 40f, x, y)
                rect.set(x - half, y - half, x + half, y + half)
                c.drawBitmap(Art.candy(-1, Kind.BOMB, bsize), null, rect, bmpPaint)
                c.restore()
            } else {
                rect.set(x - half, y - half, x + half, y + half)
                c.drawBitmap(Art.candy(k.color, k.kind, bsize), null, rect, bmpPaint)
            }
            if (k.bonusTime > 0) {
                val bx = x + cell * 0.26f
                val by = y - cell * 0.26f
                paint.color = Color.rgb(40, 170, 80)
                c.drawCircle(bx, by, cell * 0.2f * k.scale, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = cell * 0.04f
                paint.color = Color.WHITE
                c.drawCircle(bx, by, cell * 0.2f * k.scale, paint)
                paint.style = Paint.Style.FILL
                text.textSize = cell * 0.2f
                text.color = Color.WHITE
                c.drawText("+${k.bonusTime}", bx, by + cell * 0.07f, text)
            }
        }
        c.restore()

        for (i in cells.indices) {
            val cl = cells[i]
            if (!cl.blocked) continue
            val x = boardL + (i % cols) * cell
            val y = boardT + (i / cols) * cell
            if (cl.chocolate) drawChocolate(c, x, y) else drawFrosting(c, x, y, cl.frosting)
        }

        for (d in dying) {
            val b = d.bmp ?: continue
            val s = if (d.t < 0.07f) 1f + d.t * 3f else maxOf(0f, 1.2f - (d.t - 0.07f) * 5.2f)
            val half = bsize * s / 2
            bmpPaint.alpha = (255 * (1f - d.t / 0.3f)).toInt().coerceIn(0, 255)
            rect.set(d.x - half, d.y - half, d.x + half, d.y + half)
            c.drawBitmap(b, null, rect, bmpPaint)
        }
        bmpPaint.alpha = 255

        for (f in fx) drawFx(c, f)

        for (p in particles) {
            paint.color = p.color
            paint.alpha = (255 * (1f - p.t / p.max)).toInt().coerceIn(0, 255)
            if (p.star) {
                c.save()
                c.rotate(p.t * 400f, p.x, p.y)
                c.drawRect(p.x - p.size, p.y - p.size * 0.35f, p.x + p.size, p.y + p.size * 0.35f, paint)
                c.drawRect(p.x - p.size * 0.35f, p.y - p.size, p.x + p.size * 0.35f, p.y + p.size, paint)
                c.restore()
            } else c.drawCircle(p.x, p.y, p.size, paint)
        }
        paint.alpha = 255

        for (f in floats) {
            text.alpha = (255 * (1f - (f.t / 1.1f).let { it * it })).toInt().coerceIn(0, 255)
            outlined(c, f.text, f.x, f.y, cell * 0.42f, Color.WHITE, f.color)
        }
        text.alpha = 255
    }

    private fun drawFrosting(c: Canvas, x: Float, y: Float, layers: Int) {
        val rr = cell * 0.16f
        val cols = intArrayOf(Color.rgb(255, 250, 245), Color.rgb(255, 214, 232), Color.rgb(200, 230, 255))
        for (l in 0 until layers) {
            val o = l * cell * 0.05f
            rect.set(x + cell * 0.05f, y + cell * 0.08f - o, x + cell * 0.95f, y + cell * 0.95f - o)
            paint.color = Art.darker(cols[l % 3], 0.15f)
            c.drawRoundRect(rect, rr, rr, paint)
            rect.bottom -= cell * 0.07f
            paint.color = cols[l % 3]
            c.drawRoundRect(rect, rr, rr, paint)
        }
        paint.color = Color.rgb(240, 90, 150)
        val top = y + cell * 0.12f - (layers - 1) * cell * 0.05f
        path.reset()
        path.moveTo(x + cell * 0.12f, top + cell * 0.12f)
        for (k in 0..4) path.quadTo(x + cell * (0.2f + k * 0.16f), top + cell * (if (k % 2 == 0) 0.32f else 0.05f), x + cell * (0.28f + k * 0.16f), top + cell * 0.15f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = cell * 0.06f
        paint.strokeCap = Paint.Cap.ROUND
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawChocolate(c: Canvas, x: Float, y: Float) {
        val rr = cell * 0.12f
        rect.set(x + cell * 0.04f, y + cell * 0.04f, x + cell * 0.96f, y + cell * 0.96f)
        paint.color = Color.rgb(70, 35, 15)
        c.drawRoundRect(rect, rr, rr, paint)
        paint.color = Color.rgb(120, 65, 30)
        val h = cell * 0.4f
        for (a in 0..1) for (b in 0..1) {
            rect.set(x + cell * 0.1f + a * h, y + cell * 0.1f + b * h, x + cell * 0.1f + a * h + h * 0.9f, y + cell * 0.1f + b * h + h * 0.9f)
            c.drawRoundRect(rect, rr * 0.6f, rr * 0.6f, paint)
        }
        paint.color = Color.argb(70, 255, 255, 255)
        rect.set(x + cell * 0.14f, y + cell * 0.12f, x + cell * 0.45f, y + cell * 0.2f)
        c.drawRoundRect(rect, rr, rr, paint)
    }

    private fun drawFx(c: Canvas, f: Fx) {
        val k = f.t / f.dur
        val a = ((1 - k) * 255).toInt().coerceIn(0, 255)
        when (f.kind) {
            0 -> {
                val w = cell * 0.55f * (1 - k)
                paint.color = Color.argb(a / 2, 255, 255, 200)
                if (f.r2 == 1) {
                    val y = cy(f.r.toFloat())
                    c.drawRect(boardL, y - w, boardL + def.cols * cell, y + w, paint)
                    paint.color = Color.argb(a, 255, 255, 255)
                    c.drawRect(boardL, y - w * 0.35f, boardL + def.cols * cell, y + w * 0.35f, paint)
                } else {
                    val x = cx(f.c.toFloat())
                    c.drawRect(x - w, boardT, x + w, boardT + def.rows * cell, paint)
                    paint.color = Color.argb(a, 255, 255, 255)
                    c.drawRect(x - w * 0.35f, boardT, x + w * 0.35f, boardT + def.rows * cell, paint)
                }
            }
            1 -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = cell * 0.3f * (1 - k)
                paint.color = Color.argb(a, 255, 230, 120)
                c.drawCircle(cx(f.c.toFloat()), cy(f.r.toFloat()), cell * (f.r2 + 0.8f) * (0.3f + k), paint)
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(a / 3, 255, 255, 255)
                c.drawCircle(cx(f.c.toFloat()), cy(f.r.toFloat()), cell * (f.r2 + 0.5f) * (0.3f + k * 0.7f), paint)
            }
            else -> {
                val r = Random(f.seed)
                val x1 = cx(f.c.toFloat()); val y1 = cy(f.r.toFloat())
                val x2 = cx(f.c2.toFloat()); val y2 = cy(f.r2.toFloat())
                path.reset()
                path.moveTo(x1, y1)
                for (s in 1 until 6) {
                    val t = s / 6f
                    path.lineTo(x1 + (x2 - x1) * t + (r.nextFloat() - 0.5f) * cell * 0.5f, y1 + (y2 - y1) * t + (r.nextFloat() - 0.5f) * cell * 0.5f)
                }
                path.lineTo(x2, y2)
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = cell * 0.14f
                paint.color = Color.argb(a / 2, 180, 120, 255)
                c.drawPath(path, paint)
                paint.strokeWidth = cell * 0.05f
                paint.color = Color.argb(a, 255, 255, 255)
                c.drawPath(path, paint)
                paint.style = Paint.Style.FILL
            }
        }
    }

    private fun panel(c: Canvas, r: RectF, radius: Float) {
        paint.color = Color.argb(70, 0, 0, 0)
        rect.set(r.left, r.top + radius * 0.25f, r.right, r.bottom + radius * 0.25f)
        c.drawRoundRect(rect, radius, radius, paint)
        paint.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.rgb(255, 245, 252), Color.rgb(250, 205, 230), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, radius, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = radius * 0.18f
        paint.color = Color.rgb(200, 90, 160)
        c.drawRoundRect(r, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        text.textSize = size
        text.color = color
        text.style = Paint.Style.FILL
        c.drawText(s, x, y, text)
    }

    private fun drawHud(c: Canvas) {
        val w = width.toFloat()
        val pad = w * 0.025f
        val purple = Color.rgb(110, 30, 110)
        val box = RectF(pad, pad, w - pad, pad + hudH)
        panel(c, box, hudH * 0.16f)
        label(c, "Nível ${def.number}", w / 2, box.top + hudH * 0.17f, hudH * 0.13f, purple)

        // jogadas
        val mW = box.width() * 0.24f
        val mx = box.left + mW / 2 + pad
        if (engine.timed) {
            val t = kotlin.math.ceil(engine.timeLeft).toInt()
            label(c, "Tempo", mx, box.top + hudH * 0.36f, hudH * 0.12f, purple)
            val urgent = t <= 10 && t > 0
            val sz = hudH * (if (urgent) 0.34f + 0.04f * sin(time * 10f) else 0.34f)
            outlined(c, "${t / 60}:${"%02d".format(t % 60)}", mx, box.top + hudH * 0.78f, sz, if (urgent || t == 0) Color.rgb(255, 90, 90) else Color.WHITE, purple)
        } else {
            label(c, "Jogadas", mx, box.top + hudH * 0.36f, hudH * 0.12f, purple)
            val m = engine.movesLeft
            outlined(c, "$m", mx, box.top + hudH * 0.8f, hudH * 0.4f, if (m <= 5) Color.rgb(255, 90, 90) else Color.WHITE, purple)
        }

        // pontuação e estrelas
        val sx0 = box.right - box.width() * 0.36f
        val sx1 = box.right - pad * 1.5f
        label(c, fmt(displayScore.toInt()), (sx0 + sx1) / 2, box.top + hudH * 0.42f, hudH * 0.17f, purple)
        val barT = box.top + hudH * 0.58f
        val barB = barT + hudH * 0.12f
        rect.set(sx0, barT, sx1, barB)
        paint.color = Color.argb(80, 110, 30, 110)
        c.drawRoundRect(rect, hudH, hudH, paint)
        val max = def.stars[2].toFloat()
        val fill = (displayScore / max).coerceIn(0f, 1f)
        if (fill > 0f) {
            rect.set(sx0, barT, sx0 + (sx1 - sx0) * fill, barB)
            paint.shader = LinearGradient(sx0, 0f, sx1, 0f, Color.rgb(255, 200, 40), Color.rgb(255, 90, 160), Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, hudH, hudH, paint)
            paint.shader = null
        }
        for (k in 0 until 3) {
            val x = sx0 + (sx1 - sx0) * (def.stars[k] / max).coerceIn(0.08f, 1f)
            drawStar(c, x, barB + hudH * 0.1f, hudH * 0.11f, engine.score >= def.stars[k])
        }

        // objetivo
        val ox0 = box.left + mW + pad
        val ox1 = sx0 - pad
        val ocx = (ox0 + ox1) / 2
        val icon = (hudH * 0.36f).toInt()
        val iy = box.top + hudH * 0.3f
        when (def.mode) {
            Mode.SCORE -> {
                label(c, "Objetivo", ocx, box.top + hudH * 0.42f, hudH * 0.12f, purple)
                outlined(c, fmt(def.stars[0]), ocx, box.top + hudH * 0.72f, hudH * 0.2f, Color.WHITE, purple)
                label(c, "pontos", ocx, box.top + hudH * 0.9f, hudH * 0.1f, purple)
            }
            Mode.JELLY -> {
                rect.set(ocx - icon / 2f, iy, ocx + icon / 2f, iy + icon)
                paint.color = Color.rgb(240, 100, 200)
                c.drawRoundRect(rect, icon * 0.25f, icon * 0.25f, paint)
                paint.color = Color.argb(120, 255, 255, 255)
                rect.set(ocx - icon * 0.35f, iy + icon * 0.12f, ocx + icon * 0.15f, iy + icon * 0.28f)
                c.drawRoundRect(rect, icon * 0.1f, icon * 0.1f, paint)
                val left = engine.jellyLeft()
                outlined(c, if (left == 0) "✓" else "$left", ocx, iy + icon + hudH * 0.25f, hudH * 0.2f, Color.WHITE, purple)
            }
            Mode.INGREDIENTS -> {
                rect.set(ocx - icon * 1.05f, iy, ocx - icon * 0.05f, iy + icon)
                c.drawBitmap(Art.candy(0, Kind.INGREDIENT, icon), null, rect, bmpPaint)
                rect.set(ocx + icon * 0.05f, iy, ocx + icon * 1.05f, iy + icon)
                c.drawBitmap(Art.candy(1, Kind.INGREDIENT, icon), null, rect, bmpPaint)
                outlined(c, "${engine.ingredientsCollected}/${def.ingredients}", ocx, iy + icon + hudH * 0.25f, hudH * 0.2f, Color.WHITE, purple)
            }
            Mode.ORDERS -> {
                val n = engine.orders.size
                val span = (ox1 - ox0) / n
                engine.orders.forEachIndexed { k, o ->
                    val x = ox0 + span * (k + 0.5f)
                    rect.set(x - icon / 2f, iy, x + icon / 2f, iy + icon)
                    c.drawBitmap(Art.candy(o.color, Kind.NORMAL, icon), null, rect, bmpPaint)
                    val left = o.need - o.got
                    outlined(c, if (left <= 0) "✓" else "$left", x, iy + icon + hudH * 0.25f, hudH * 0.18f, Color.WHITE, purple)
                }
            }
        }
    }

    private fun drawStar(c: Canvas, x: Float, y: Float, r: Float, on: Boolean) {
        path.reset()
        for (i in 0 until 10) {
            val a = Math.toRadians(-90.0 + i * 36.0)
            val rad = if (i % 2 == 0) r else r * 0.45f
            val px = x + (rad * cos(a)).toFloat()
            val py = y + (rad * sin(a)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        paint.color = if (on) Color.rgb(255, 205, 40) else Color.rgb(200, 170, 200)
        c.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.18f
        paint.color = if (on) Color.rgb(200, 120, 0) else Color.rgb(150, 110, 150)
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
    }

    private fun roundButton(c: Canvas, r: RectF, active: Boolean) {
        val rad = r.width() / 2
        paint.color = Color.argb(80, 0, 0, 0)
        c.drawCircle(r.centerX(), r.centerY() + rad * 0.08f, rad, paint)
        paint.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            if (active) Color.rgb(255, 240, 120) else Color.rgb(255, 160, 210),
            if (active) Color.rgb(255, 170, 0) else Color.rgb(200, 50, 140), Shader.TileMode.CLAMP)
        c.drawCircle(r.centerX(), r.centerY(), rad, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = rad * 0.1f
        paint.color = Color.WHITE
        c.drawCircle(r.centerX(), r.centerY(), rad * 0.95f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawBottom(c: Canvas) {
        roundButton(c, pauseRect, false)
        val rad = pauseRect.width() / 2
        paint.color = Color.WHITE
        c.drawRoundRect(pauseRect.centerX() - rad * 0.35f, pauseRect.centerY() - rad * 0.4f, pauseRect.centerX() - rad * 0.1f, pauseRect.centerY() + rad * 0.4f, rad * 0.08f, rad * 0.08f, paint)
        c.drawRoundRect(pauseRect.centerX() + rad * 0.1f, pauseRect.centerY() - rad * 0.4f, pauseRect.centerX() + rad * 0.35f, pauseRect.centerY() + rad * 0.4f, rad * 0.08f, rad * 0.08f, paint)
        for ((b, r) in boosterRects) {
            val active = (b == Booster.HAMMER && hammerMode) || (b == Booster.SWITCH && engine.freeSwitch)
            roundButton(c, r, active)
            text.textSize = r.width() * 0.42f
            text.color = Color.BLACK
            val fm = text.fontMetrics
            c.drawText(b.icon, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2, text)
            val n = prog.boosters(b)
            val bx = r.right - r.width() * 0.12f
            val by = r.top + r.width() * 0.12f
            paint.color = if (n > 0) Color.rgb(60, 170, 60) else Color.rgb(255, 140, 0)
            c.drawCircle(bx, by, r.width() * 0.2f, paint)
            text.textSize = r.width() * 0.22f
            text.color = Color.WHITE
            c.drawText(if (n > 0) "$n" else "+", bx, by + r.width() * 0.08f, text)
        }
    }
}
