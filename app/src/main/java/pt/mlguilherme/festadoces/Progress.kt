package pt.mlguilherme.festadoces

import android.content.Context
import java.util.TimeZone

enum class Booster(val key: String, val icon: String, val title: String, val price: Int, val desc: String) {
    HAMMER("hammer", "🔨", "Martelo", 150, "Esmaga um doce ou obstáculo à escolha"),
    SWITCH("switch", "🔄", "Troca livre", 120, "Troca dois doces vizinhos sem precisar de combinação"),
    MOVES("moves", "➕", "+5 jogadas", 180, "Dá-te mais 5 jogadas (ou +15 s nos níveis com tempo)")
}

enum class StartBooster(val key: String, val icon: String, val title: String, val price: Int, val desc: String) {
    BOMB("bomb", "💣", "Bomba de cor", 250, "Começa o nível com uma bomba de cor no tabuleiro"),
    COMBO("combo", "🍬", "Riscas + embrulhado", 200, "Começa com um doce às riscas e um embrulhado")
}

class Progress(ctx: Context) {
    private val p = ctx.getSharedPreferences("festa_doces", Context.MODE_PRIVATE)

    private fun putInt(k: String, v: Int) = p.edit().putInt(k, v).apply()
    private fun putBool(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()

    var unlocked: Int
        get() = p.getInt("unlocked", 1)
        set(v) = putInt("unlocked", v)
    var coins: Int
        get() = p.getInt("coins", 300)
        set(v) = putInt("coins", v)
    var lastSpin: Long
        get() = p.getLong("last_spin", -1)
        set(v) = p.edit().putLong("last_spin", v).apply()
    var sound: Boolean
        get() = p.getBoolean("sound", true)
        set(v) = putBool("sound", v)
    var music: Boolean
        get() = p.getBoolean("music", true)
        set(v) = putBool("music", v)
    var vibrate: Boolean
        get() = p.getBoolean("vibrate", true)
        set(v) = putBool("vibrate", v)

    fun stars(level: Int) = p.getInt("s_$level", 0)
    fun best(level: Int) = p.getInt("b_$level", 0)
    fun totalStars() = p.getInt("total_stars", 0)

    /** Records a win; returns true if it was the first time the level was beaten. */
    fun recordWin(level: Int, stars: Int, score: Int): Boolean {
        val old = stars(level)
        val first = old == 0
        val e = p.edit()
        if (stars > old) {
            e.putInt("s_$level", stars)
            e.putInt("total_stars", totalStars() + stars - old)
        }
        if (score > best(level)) e.putInt("b_$level", score)
        if (level >= unlocked && level < LevelGen.MAX_LEVEL) e.putInt("unlocked", level + 1)
        e.apply()
        return first
    }

    fun boosters(b: Booster) = p.getInt("bo_${b.key}", 3)
    fun addBooster(b: Booster, n: Int) = putInt("bo_${b.key}", maxOf(0, boosters(b) + n))

    fun startBoosters(b: StartBooster) = p.getInt("sb_${b.key}", 1)
    fun addStartBooster(b: StartBooster, n: Int) = putInt("sb_${b.key}", maxOf(0, startBoosters(b) + n))

    fun today(): Long {
        val now = System.currentTimeMillis()
        return (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L
    }
}
