package pt.mlguilherme.festadoces

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.random.Random

class MainActivity : Activity(), BoardView.Listener {

    private enum class Screen { TITLE, MAP, GAME }

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val PACK_PRICE = 900
        private const val SPIN_PRICE = 200
        private val PINK = intArrayOf(Color.rgb(255, 120, 190), Color.rgb(215, 30, 130))
        private val GREEN = intArrayOf(Color.rgb(120, 230, 90), Color.rgb(40, 160, 40))
        private val ORANGE = intArrayOf(Color.rgb(255, 205, 70), Color.rgb(245, 120, 0))
        private val BLUE = intArrayOf(Color.rgb(110, 190, 255), Color.rgb(30, 100, 220))
        private val PURPLE = intArrayOf(Color.rgb(190, 120, 255), Color.rgb(110, 40, 190))
        private val GREY = intArrayOf(Color.rgb(190, 180, 200), Color.rgb(120, 110, 140))
        private val TEXT_DARK = Color.rgb(110, 30, 110)
    }

    private lateinit var prog: Progress
    private lateinit var sound: Sound
    private lateinit var root: FrameLayout
    private var screen = Screen.TITLE
    private var board: BoardView? = null
    private var level = 1
    private var popup: View? = null
    private var popupCancel: (() -> Unit)? = null
    private var coinsView: TextView? = null
    private var starsView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prog = Progress(this)
        sound = Sound(this, prog)
        root = FrameLayout(this)
        setContentView(root)
        showTitle()
    }

    override fun onResume() {
        super.onResume()
        immersive()
        sound.startMusic()
    }

    override fun onPause() {
        super.onPause()
        sound.stopMusic()
        if (screen == Screen.GAME && popup == null) onPauseTap()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val cancel = popupCancel
        when {
            popup != null -> cancel?.invoke()
            screen == Screen.GAME -> onPauseTap()
            screen == Screen.MAP -> showTitle()
            else -> super.onBackPressed()
        }
    }

    // ---------------- UI helpers ----------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = true) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
        if (color == Color.WHITE) setShadowLayer(6f, 0f, 3f, Color.argb(150, 90, 20, 70))
    }

    private fun gradient(colors: IntArray, radius: Int, stroke: Int = Color.WHITE) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(3), stroke)
        }

    private fun button(s: String, colors: IntArray, size: Float = 20f, onClick: () -> Unit) = text(s, size).apply {
        background = gradient(colors, 26)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        isClickable = true
        setOnClickListener {
            sound.play(Sfx.CLICK)
            animate().scaleX(0.92f).scaleY(0.92f).setDuration(60).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(90).start()
            }.start()
            onClick()
        }
    }

    private fun LinearLayout.add(v: View, top: Int = 10, width: Int = MATCH) =
        addView(v, LinearLayout.LayoutParams(width, WRAP).apply { topMargin = dp(top) })

    private fun candyIcon(color: Int, kind: Kind, size: Int) = ImageView(this).apply {
        setImageBitmap(Art.candy(color, kind, dp(size)))
    }

    private fun showPopup(title: String, cancel: (() -> Unit)?, build: (LinearLayout) -> Unit) {
        closePopup()
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(160, 20, 0, 30))
            isClickable = true
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = gradient(intArrayOf(Color.rgb(255, 246, 252), Color.rgb(250, 205, 232)), 28, Color.rgb(215, 90, 165))
            setPadding(dp(20), dp(14), dp(20), dp(20))
            isClickable = true
        }
        val ribbon = text(title, 26f).apply {
            background = gradient(PINK, 20)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        panel.add(ribbon, 0)
        build(panel)
        val width = minOf(resources.displayMetrics.widthPixels * 88 / 100, dp(400))
        val scroll = android.widget.ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(panel)
        }
        overlay.addView(scroll, FrameLayout.LayoutParams(width, WRAP, Gravity.CENTER))
        if (cancel != null) overlay.setOnClickListener { cancel() }
        root.addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        panel.scaleX = 0.6f
        panel.scaleY = 0.6f
        panel.alpha = 0f
        panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(280).setInterpolator(OvershootInterpolator(1.6f)).start()
        popup = overlay
        popupCancel = cancel
    }

    private fun closePopup() {
        popup?.let { root.removeView(it) }
        popup = null
        popupCancel = null
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun refreshTop() {
        coinsView?.text = "🪙 ${fmt(prog.coins)}"
        starsView?.text = "⭐ ${prog.totalStars()}"
    }

    // ---------------- ecrãs ----------------

    private fun showTitle() {
        closePopup()
        screen = Screen.TITLE
        board = null
        root.removeAllViews()
        root.addView(TitleView(this), FrameLayout.LayoutParams(MATCH, MATCH))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(40), 0, dp(40), dp(60))
        }
        col.add(button("▶  Jogar", GREEN, 30f) { showMap() }, 0)
        col.add(button("🎡  Roleta diária", ORANGE) { showSpin() }, 14)
        col.add(button("⚙  Definições", PURPLE) { showSettings() }, 14)
        root.addView(col, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
    }

    private fun showMap() {
        closePopup()
        screen = Screen.MAP
        board = null
        root.removeAllViews()
        val map = MapView(this, prog)
        map.onLevel = { n -> showLevelIntro(n) }
        root.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))
        map.focus(prog.unlocked)

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(6))
        }
        fun chip(s: String) = text(s, 16f).apply {
            background = gradient(intArrayOf(Color.argb(200, 120, 40, 140), Color.argb(200, 70, 20, 100)), 18)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        val stars = chip("")
        val coins = chip("")
        starsView = stars
        coinsView = coins
        top.addView(stars)
        top.addView(coins, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        fun round(s: String, colors: IntArray, onClick: () -> Unit) = button(s, colors, 20f, onClick).apply {
            setPadding(0, 0, 0, 0)
        }
        val spinBtn = round("🎡", if (prog.lastSpin != prog.today()) ORANGE else GREY) { showSpin() }
        top.addView(spinBtn, LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(round("🛒", BLUE) { showShop() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(6) })
        top.addView(round("⚙", PURPLE) { showSettings() }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(6) })
        root.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        if (prog.lastSpin != prog.today()) {
            ValueAnimator.ofFloat(1f, 1.15f, 1f).apply {
                duration = 900
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    spinBtn.scaleX = it.animatedValue as Float
                    spinBtn.scaleY = it.animatedValue as Float
                }
                spinBtn.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {}
                    override fun onViewDetachedFromWindow(v: View) = cancel()
                })
                start()
            }
        }

        val play = button("▶  Jogar nível ${prog.unlocked}", GREEN, 22f) { showLevelIntro(prog.unlocked) }
        root.addView(play, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(24) })
        refreshTop()
    }

    private fun objectiveText(def: LevelDef): String = when (def.mode) {
        Mode.SCORE -> if (def.timeLimit > 0) "⏱ Faz ${fmt(def.stars[0])} pontos antes do tempo acabar! Os doces com +5 dão mais tempo." else "Faz ${fmt(def.stars[0])} pontos!"
        Mode.JELLY -> "Limpa toda a gelatina! 🟪"
        Mode.INGREDIENTS -> "Leva ${def.ingredients} ${if (def.ingredients == 1) "ingrediente" else "ingredientes"} até às setas do fundo! 🍒🌰"
        Mode.ORDERS -> "Recolhe os doces pedidos:"
    }

    private fun starsRow(n: Int, size: Float) = text("★".repeat(n) + "☆".repeat(3 - n), size, Color.rgb(255, 180, 0))

    private fun showLevelIntro(n: Int) {
        val def = LevelGen.create(n)
        showPopup("Nível $n", { closePopup() }) { p ->
            p.add(text("Episódio ${LevelGen.episode(n) + 1}: ${LevelGen.episodeName(LevelGen.episode(n))}", 14f, TEXT_DARK, false), 6)
            p.add(starsRow(prog.stars(n), 34f), 6)
            p.add(text(objectiveText(def), 19f, TEXT_DARK), 8)
            if (def.mode == Mode.ORDERS) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                for ((color, need) in def.orders) {
                    row.addView(candyIcon(color, Kind.NORMAL, 40))
                    row.addView(text("×$need  ", 18f, TEXT_DARK))
                }
                p.add(row, 6)
            }
            if (def.frosting.isNotEmpty()) p.add(text("Cuidado com o merengue: parte-o com combinações ao lado!", 13f, TEXT_DARK, false), 6)
            if (def.chocolate.isNotEmpty()) p.add(text("O chocolate cresce se não o destruíres!", 13f, TEXT_DARK, false), 4)
            val limit = if (def.timeLimit > 0) "Tempo: ${def.timeLimit / 60}:${"%02d".format(def.timeLimit % 60)}" else "Jogadas: ${def.moves}"
            p.add(text(limit, 18f, TEXT_DARK), 10)
            if (prog.best(n) > 0) p.add(text("Melhor: ${fmt(prog.best(n))}", 14f, TEXT_DARK, false), 2)

            p.add(text("Boosters iniciais", 15f, TEXT_DARK), 12)
            val chosen = HashSet<StartBooster>()
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (sb in StartBooster.values()) {
                fun label() = "${sb.icon} " + (if (prog.startBoosters(sb) > 0) "×${prog.startBoosters(sb)}" else "${sb.price}🪙") +
                    if (sb in chosen) " ✔" else ""
                val v = button("", GREY, 16f) {}
                v.text = label()
                v.setPadding(dp(10), dp(8), dp(10), dp(8))
                v.setOnClickListener {
                    sound.play(Sfx.CLICK)
                    if (sb in chosen) {
                        chosen.remove(sb)
                    } else if (prog.startBoosters(sb) > 0 || prog.coins >= sb.price) {
                        chosen.add(sb)
                        toast(sb.desc)
                    } else {
                        toast("Moedas insuficientes")
                    }
                    v.text = label()
                    v.background = gradient(if (sb in chosen) ORANGE else GREY, 26)
                }
                row.addView(v, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
            }
            p.add(row, 6)

            p.add(button("Jogar!", GREEN, 26f) {
                val use = HashSet<StartBooster>()
                for (sb in chosen) {
                    if (prog.startBoosters(sb) > 0) {
                        prog.addStartBooster(sb, -1); use.add(sb)
                    } else if (prog.coins >= sb.price) {
                        prog.coins -= sb.price; use.add(sb)
                    }
                }
                showGame(n, use)
            }, 16)
        }
    }

    private fun showGame(n: Int, start: Set<StartBooster> = emptySet()) {
        closePopup()
        screen = Screen.GAME
        level = n
        root.removeAllViews()
        val b = BoardView(this, LevelGen.create(n), sound, prog)
        b.engine.placeStart(StartBooster.BOMB in start, StartBooster.COMBO in start)
        b.listener = this
        board = b
        root.addView(b, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    // ---------------- callbacks do tabuleiro ----------------

    override fun onWon(stars: Int, score: Int) {
        val oldBest = prog.best(level)
        val first = prog.recordWin(level, stars, score)
        var reward = stars * 15 + if (first) 25 else 0
        var gift: Booster? = null
        if (first && stars == 3) {
            gift = Booster.values().random()
            prog.addBooster(gift, 1)
        }
        if (level % LevelGen.EPISODE == 0 && first) reward += 100
        prog.coins += reward
        showPopup("Nível concluído!", null) { p ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val starViews = (0 until 3).map { text("★", 56f, Color.rgb(210, 190, 215)) }
            starViews.forEach { row.addView(it, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(4); marginEnd = dp(4) }) }
            p.add(row, 8)
            for (k in 0 until stars) {
                root.postDelayed({
                    val v = starViews[k]
                    v.setTextColor(Color.rgb(255, 190, 0))
                    v.scaleX = 2f; v.scaleY = 2f
                    v.animate().scaleX(1f).scaleY(1f).setDuration(350).setInterpolator(OvershootInterpolator(3f)).start()
                    sound.play(Sfx.STAR, 1f + k * 0.12f)
                }, 450L + k * 380L)
            }
            val scoreView = text("0", 30f, TEXT_DARK)
            p.add(scoreView, 4)
            ValueAnimator.ofInt(0, score).apply {
                duration = 1200
                addUpdateListener { scoreView.text = fmt(it.animatedValue as Int) }
                start()
            }
            if (score > oldBest && !first) p.add(text("Novo recorde!", 16f, Color.rgb(230, 60, 140)), 2)
            p.add(text("+$reward 🪙", 22f, TEXT_DARK), 8)
            if (gift != null) p.add(text("Prémio 3 estrelas: +1 ${gift.icon} ${gift.title}", 15f, TEXT_DARK), 4)
            if (level % LevelGen.EPISODE == 0 && first) p.add(text("Episódio completo! 🎉", 18f, Color.rgb(230, 60, 140)), 4)
            if (level < LevelGen.MAX_LEVEL) {
                p.add(button("Seguinte ▶", GREEN, 24f) {
                    showMap()
                    showLevelIntro(level + 1)
                }, 16)
            } else {
                p.add(text("Completaste todos os níveis! És uma lenda doce! 👑", 18f, TEXT_DARK), 10)
            }
            p.add(button("Mapa", BLUE, 18f) { showMap() }, 10)
        }
    }

    override fun onGoal() {
        val b = board ?: return
        val e = b.engine
        b.paused = true
        val left = if (e.timed) "${kotlin.math.ceil(e.timeLeft).toInt()} segundos" else "${e.movesLeft} jogadas"
        showPopup("Objetivo cumprido! 🎉", null) { p ->
            p.add(starsRow(e.stars().coerceAtLeast(1), 34f), 6)
            p.add(text("Pontos: ${fmt(e.score)}", 20f, TEXT_DARK), 6)
            p.add(text("Ainda tens $left.", 17f, TEXT_DARK), 6)
            p.add(text("Avançar agora: o que sobra vira bónus na Festa Final.\nContinuar: joga até ao fim para fazer mais pontos e estrelas.", 14f, TEXT_DARK, false), 6)
            p.add(button("Avançar ▶", GREEN, 22f) {
                closePopup()
                b.paused = false
                e.chooseFinish()
            }, 14)
            p.add(button("Continuar a jogar", ORANGE, 18f) {
                closePopup()
                b.paused = false
                e.chooseContinue()
            }, 10)
        }
    }

    override fun onLost() {
        val b = board ?: return
        val def = b.def
        val e = b.engine
        val missing = when (def.mode) {
            Mode.SCORE -> "Faltam ${fmt(maxOf(0, def.stars[0] - e.score))} pontos."
            Mode.JELLY -> "Falta limpar ${e.jellyLeft()} gelatinas."
            Mode.INGREDIENTS -> "Faltam ${def.ingredients - e.ingredientsCollected} ingredientes."
            Mode.ORDERS -> "Faltam " + e.orders.filter { it.got < it.need }.joinToString { "${it.need - it.got}" } + " doces."
        }
        showPopup(if (e.timed) "Tempo esgotado!" else "Sem jogadas!", null) { p ->
            p.add(text("😢", 52f), 6)
            p.add(text(missing, 18f, TEXT_DARK), 6)
            val extra = if (e.timed) "+15 segundos" else "+5 jogadas"
            val owned = prog.boosters(Booster.MOVES)
            if (owned > 0) {
                p.add(button("➕ Usar $extra (tens $owned)", GREEN, 18f) {
                    prog.addBooster(Booster.MOVES, -1)
                    closePopup()
                    b.continueWithMoves(5)
                }, 14)
            } else {
                p.add(button("➕ $extra por ${Booster.MOVES.price} 🪙", GREEN, 18f) {
                    if (prog.coins >= Booster.MOVES.price) {
                        prog.coins -= Booster.MOVES.price
                        closePopup()
                        b.continueWithMoves(5)
                    } else toast("Moedas insuficientes (tens ${prog.coins})")
                }, 14)
            }
            p.add(button("Tentar de novo", ORANGE, 18f) { showGame(level) }, 10)
            p.add(button("Desistir", GREY, 18f) { showMap() }, 10)
        }
    }

    override fun onPauseTap() {
        val b = board ?: return
        b.paused = true
        val resume = {
            closePopup()
            b.paused = false
        }
        showPopup("Pausa", resume) { p ->
            p.add(text("Nível $level", 18f, TEXT_DARK), 6)
            addToggles(p)
            p.add(button("▶  Continuar", GREEN, 22f) { resume() }, 14)
            if (b.engine.playOn && b.engine.idle) {
                p.add(button("🏁  Terminar e avançar", PINK, 18f) {
                    resume()
                    b.engine.chooseFinish()
                }, 10)
            }
            p.add(button("↻  Recomeçar", ORANGE, 18f) { showGame(level) }, 10)
            p.add(button("🗺  Sair para o mapa", BLUE, 18f) { showMap() }, 10)
        }
    }

    override fun onBoosterTap(b: Booster) {
        val bv = board ?: return
        if (prog.boosters(b) > 0) {
            bv.activate(b)
            return
        }
        bv.paused = true
        val resume = {
            closePopup()
            bv.paused = false
        }
        showPopup("${b.icon} ${b.title}", resume) { p ->
            p.add(text(b.desc, 16f, TEXT_DARK, false), 8)
            p.add(text("Tens ${fmt(prog.coins)} 🪙", 16f, TEXT_DARK), 8)
            p.add(button("Comprar por ${b.price} 🪙", GREEN, 20f) {
                if (prog.coins >= b.price) {
                    prog.coins -= b.price
                    prog.addBooster(b, 1)
                    resume()
                } else toast("Moedas insuficientes")
            }, 12)
            p.add(button("Cancelar", GREY, 18f) { resume() }, 10)
        }
    }

    override fun onBoosterUsed(b: Booster) {
        prog.addBooster(b, -1)
    }

    // ---------------- roleta, loja, definições ----------------

    private val prizes = listOf("50🪙", "🔨", "100🪙", "🔄", "250🪙", "➕5", "�", "500🪙")
    private val weights = intArrayOf(22, 14, 20, 14, 10, 12, 5, 3)

    private fun award(i: Int): String = when (i) {
        0 -> { prog.coins += 50; "50 moedas" }
        1 -> { prog.addBooster(Booster.HAMMER, 1); "1 Martelo" }
        2 -> { prog.coins += 100; "100 moedas" }
        3 -> { prog.addBooster(Booster.SWITCH, 1); "1 Troca livre" }
        4 -> { prog.coins += 250; "250 moedas" }
        5 -> { prog.addBooster(Booster.MOVES, 1); "1 × +5 jogadas" }
        6 -> { prog.addStartBooster(StartBooster.BOMB, 1); "1 Bomba de cor inicial" }
        else -> { prog.coins += 500; "500 moedas" }
    }

    private fun showSpin() {
        showPopup("Roleta diária", { closePopup(); refreshTop() }) { p ->
            val wheel = WheelView(this, prizes, sound)
            p.addView(wheel, LinearLayout.LayoutParams(MATCH, dp(290)).apply { topMargin = dp(8) })
            val result = text("", 18f, TEXT_DARK)
            p.add(result, 4)
            val free = prog.lastSpin != prog.today()
            val btn = button(if (free) "Rodar grátis!" else "Rodar por $SPIN_PRICE 🪙", ORANGE, 22f) {}
            btn.setOnClickListener {
                if (wheel.spinning) return@setOnClickListener
                val isFree = prog.lastSpin != prog.today()
                if (!isFree) {
                    if (prog.coins < SPIN_PRICE) {
                        toast("Moedas insuficientes"); return@setOnClickListener
                    }
                    prog.coins -= SPIN_PRICE
                }
                prog.lastSpin = prog.today()
                sound.play(Sfx.CLICK)
                result.text = ""
                var roll = Random.nextInt(weights.sum())
                var idx = 0
                while (roll >= weights[idx]) {
                    roll -= weights[idx]; idx++
                }
                wheel.spin(idx) {
                    result.text = "Ganhaste: ${award(idx)}! 🎉"
                    sound.play(Sfx.WIN)
                    btn.text = "Rodar por $SPIN_PRICE 🪙"
                    refreshTop()
                }
            }
            p.add(btn, 10)
            p.add(button("Fechar", GREY, 18f) { closePopup(); refreshTop() }, 10)
        }
    }

    private fun showShop() {
        showPopup("Loja", { closePopup(); refreshTop() }) { p ->
            p.add(text("Tens ${fmt(prog.coins)} 🪙", 20f, TEXT_DARK), 8)
            p.add(text("Ganha moedas a passar níveis e na roleta diária.", 13f, TEXT_DARK, false), 2)
            for (b in Booster.values()) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = gradient(intArrayOf(Color.rgb(255, 255, 255), Color.rgb(255, 230, 245)), 16, Color.rgb(230, 150, 200))
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                }
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                info.addView(text("${b.icon} ${b.title} (${prog.boosters(b)})", 17f, TEXT_DARK).apply { gravity = Gravity.START })
                info.addView(text(b.desc, 12f, TEXT_DARK, false).apply { gravity = Gravity.START })
                row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
                row.addView(button("${b.price}🪙", GREEN, 16f) {
                    if (prog.coins >= b.price) {
                        prog.coins -= b.price
                        prog.addBooster(b, 1)
                        sound.play(Sfx.COLLECT)
                        showShop()
                    } else toast("Moedas insuficientes")
                }.apply { setPadding(dp(10), dp(8), dp(10), dp(8)) })
                p.add(row, 10)
            }
            for (sb in StartBooster.values()) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = gradient(intArrayOf(Color.rgb(255, 255, 240), Color.rgb(255, 240, 200)), 16, Color.rgb(240, 180, 80))
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                }
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                info.addView(text("${sb.icon} ${sb.title} (${prog.startBoosters(sb)})", 17f, TEXT_DARK).apply { gravity = Gravity.START })
                info.addView(text(sb.desc, 12f, TEXT_DARK, false).apply { gravity = Gravity.START })
                row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
                row.addView(button("${sb.price}🪙", GREEN, 16f) {
                    if (prog.coins >= sb.price) {
                        prog.coins -= sb.price
                        prog.addStartBooster(sb, 1)
                        sound.play(Sfx.COLLECT)
                        showShop()
                    } else toast("Moedas insuficientes")
                }.apply { setPadding(dp(10), dp(8), dp(10), dp(8)) })
                p.add(row, 10)
            }
            p.add(button("🎁 Pacote doce: 3 de cada — $PACK_PRICE 🪙", PURPLE, 17f) {
                if (prog.coins >= PACK_PRICE) {
                    prog.coins -= PACK_PRICE
                    Booster.values().forEach { prog.addBooster(it, 3) }
                    sound.play(Sfx.COLLECT)
                    showShop()
                } else toast("Moedas insuficientes")
            }, 14)
            p.add(button("Fechar", GREY, 18f) { closePopup(); refreshTop() }, 10)
        }
    }

    private fun addToggles(p: LinearLayout) {
        fun label(name: String, on: Boolean) = "$name: ${if (on) "Ligado" else "Desligado"}"
        p.add(button(label("🔊 Som", prog.sound), PURPLE, 17f) {}.also { v ->
            v.setOnClickListener {
                prog.sound = !prog.sound
                v.text = label("🔊 Som", prog.sound)
                sound.play(Sfx.CLICK)
            }
        }, 10)
        p.add(button(label("🎵 Música", prog.music), PURPLE, 17f) {}.also { v ->
            v.setOnClickListener {
                prog.music = !prog.music
                v.text = label("🎵 Música", prog.music)
                sound.refreshMusic()
            }
        }, 8)
        p.add(button(label("📳 Vibração", prog.vibrate), PURPLE, 17f) {}.also { v ->
            v.setOnClickListener {
                prog.vibrate = !prog.vibrate
                v.text = label("📳 Vibração", prog.vibrate)
            }
        }, 8)
    }

    private fun showSettings() {
        showPopup("Definições", { closePopup() }) { p ->
            addToggles(p)
            p.add(button("❓ Como jogar", BLUE, 17f) { showHelp() }, 14)
            p.add(text("Festa dos Doces 1.0 — joga totalmente offline.", 12f, TEXT_DARK, false), 12)
            p.add(button("Fechar", GREY, 18f) { closePopup() }, 10)
        }
    }

    private fun showHelp() {
        showPopup("Como jogar", { closePopup() }) { p ->
            val rows = listOf(
                Triple(0, Kind.NORMAL, "Arrasta um doce para trocar com o vizinho e junta 3 ou mais iguais."),
                Triple(4, Kind.STRIPED_H, "4 em linha: doce às riscas — limpa uma linha ou coluna."),
                Triple(1, Kind.WRAPPED, "Forma em L ou T: doce embrulhado — explode à volta, duas vezes!"),
                Triple(-1, Kind.BOMB, "5 em linha: bomba de cor — troca-a com um doce para limpar essa cor."),
                Triple(5, Kind.STRIPED_V, "Troca dois doces especiais entre si para combos enormes!")
            )
            for ((color, kind, s) in rows) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(candyIcon(color, kind, 44))
                row.addView(text(s, 14f, TEXT_DARK, false).apply { gravity = Gravity.START; setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f))
                p.add(row, 8)
            }
            p.add(text("Objetivos: pontos, gelatina, ingredientes e pedidos. Usa os boosters 🔨 🔄 ➕ quando estiveres em apuros, e os boosters iniciais 💣 🍬 antes de começar um nível!", 14f, TEXT_DARK, false), 10)
            p.add(button("Percebi!", GREEN, 20f) { closePopup() }, 14)
        }
    }
}
