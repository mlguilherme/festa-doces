package pt.mlguilherme.festadoces

import kotlin.random.Random

enum class Kind { NORMAL, STRIPED_H, STRIPED_V, WRAPPED, BOMB, INGREDIENT }

class Candy(var color: Int, var kind: Kind = Kind.NORMAL) {
    // Visual state, animated by the view toward the grid position.
    var vr = 0f
    var vc = 0f
    var vel = 0f
    var scale = 1f

    // A wrapped candy that already exploded once and will explode again after the fall.
    var armed = false
    var bonusTime = 0

    val special get() = kind == Kind.STRIPED_H || kind == Kind.STRIPED_V || kind == Kind.WRAPPED || kind == Kind.BOMB
    val striped get() = kind == Kind.STRIPED_H || kind == Kind.STRIPED_V
    val matchable get() = kind != Kind.BOMB && kind != Kind.INGREDIENT && !armed
}

class Cell {
    var hole = false
    var jelly = 0
    var frosting = 0
    var chocolate = false
    var candy: Candy? = null
    val blocked get() = frosting > 0 || chocolate
}

enum class Mode { SCORE, JELLY, INGREDIENTS, ORDERS }

class LevelDef(
    val number: Int,
    val rows: Int,
    val cols: Int,
    val mode: Mode,
    val moves: Int,
    val colors: Int,
    val holes: Set<Int>,
    val jelly: Map<Int, Int>,
    val frosting: Map<Int, Int>,
    val chocolate: Set<Int>,
    val ingredients: Int,
    val orders: List<Pair<Int, Int>>,
    val stars: IntArray,
    /** Seconds on the clock; 0 means the level is limited by moves instead. */
    val timeLimit: Int = 0
)

object LevelGen {
    const val MAX_LEVEL = 3000
    const val EPISODE = 15
    private const val N = 9

    fun create(n: Int): LevelDef {
        val rnd = Random(n * 9973L + 7L)
        val holes = shape(n, rnd)
        val playable = (0 until N * N).filter { it !in holes }
        fun rc(i: Int) = Pair(i / N, i % N)

        val mode = when {
            n <= 3 -> Mode.SCORE
            n <= 6 -> Mode.JELLY
            n <= 8 -> Mode.INGREDIENTS
            n <= 10 -> Mode.ORDERS
            n == 15 -> Mode.SCORE
            else -> {
                val x = rnd.nextDouble()
                when {
                    x < 0.36 -> Mode.JELLY
                    x < 0.60 -> Mode.ORDERS
                    x < 0.80 -> Mode.INGREDIENTS
                    else -> Mode.SCORE
                }
            }
        }
        val colors = if (n < 8) 5 else if (rnd.nextDouble() < minOf(0.6, n / 160.0)) 6 else 5

        val frosting = HashMap<Int, Int>()
        if (n == 12 || (n > 12 && rnd.nextDouble() < 0.45)) {
            val layers = { 1 + rnd.nextInt(1 + minOf(2, n / 40)) }
            when (rnd.nextInt(3)) {
                0 -> {
                    val r0 = 3 + rnd.nextInt(3)
                    val l = layers()
                    for (c in 1..7) frosting[r0 * N + c] = l
                }
                1 -> {
                    val l = layers()
                    for ((r, c) in listOf(2 to 1, 2 to 6, 5 to 1, 5 to 6)) {
                        for (dr in 0..1) for (dc in 0..1) frosting[(r + dr) * N + c + dc] = l
                    }
                }
                else -> {
                    val l = layers()
                    for (r in 3..5) for (c in 3..5) frosting[r * N + c] = l
                }
            }
            frosting.keys.retainAll(playable.toSet())
        }
        val chocolate = HashSet<Int>()
        if (n == 20 || (n > 20 && rnd.nextDouble() < 0.22)) {
            for ((r, c) in listOf(7 to 0, 8 to 0, 8 to 1, 7 to 8, 8 to 8, 8 to 7)) {
                val i = r * N + c
                if (i !in holes && i !in frosting) chocolate.add(i)
            }
        }
        val free = playable.filter { it !in frosting && it !in chocolate }

        val jelly = HashMap<Int, Int>()
        var ingredients = 0
        val orders = ArrayList<Pair<Int, Int>>()
        var moves: Double
        when (mode) {
            Mode.JELLY -> {
                val pattern = if (n <= 6) 1 else rnd.nextInt(6)
                val doubleP = if (n > 25) minOf(0.5, n / 200.0) else 0.0
                val doubleOdd = rnd.nextDouble() < doubleP
                for (i in free) {
                    val (r, c) = rc(i)
                    val inside = when (pattern) {
                        0 -> true
                        1 -> r in 2..6 && c in 2..6
                        2 -> kotlin.math.abs(r - c) <= 1 || kotlin.math.abs(r + c - 8) <= 1
                        3 -> r < 2 || r > 6 || c < 2 || c > 6
                        4 -> r >= 4
                        else -> (r * 7 + minOf(c, 8 - c) * 3) % 4 < 2
                    }
                    if (inside) jelly[i] = if (doubleOdd && (r + c) % 2 == 0) 2 else 1
                }
                if (n <= 4) jelly.keys.retainAll { val (r, c) = rc(it); r in 3..5 && c in 2..6 }
                moves = jelly.values.sum() / 1.7 + 13
            }
            Mode.INGREDIENTS -> {
                ingredients = minOf(4, 1 + n / 30 + rnd.nextInt(2))
                moves = 14.0 + ingredients * 9
            }
            Mode.ORDERS -> {
                val k = when {
                    n < 20 -> 1
                    n < 60 -> 1 + rnd.nextInt(2)
                    else -> 2 + rnd.nextInt(2)
                }
                val picks = (0 until colors).shuffled(rnd).take(k)
                var total = 0
                for (col in picks) {
                    val need = minOf(45, 14 + rnd.nextInt(10) + n / 15)
                    orders.add(col to need)
                    total += need
                }
                moves = total / 4.2 + 9
            }
            Mode.SCORE -> moves = 18.0 + rnd.nextInt(10)
        }
        moves += frosting.values.sum() / 6.0 + chocolate.size * 0.8
        var f = 1.25 - 0.28 * minOf(1.0, n / 250.0)
        if (n > 10 && n % 9 == 0) f *= 0.88
        val mv = (moves * f).toInt().coerceIn(12, 60)

        val ppm = if (colors == 5) 900 else 650
        val stars = when (mode) {
            Mode.SCORE -> intArrayOf(mv * ppm * 2 / 5, mv * ppm * 3 / 4, mv * ppm * 11 / 10)
            else -> {
                val bonus = jelly.values.sum() * 1000 + ingredients * 10000
                intArrayOf(1000, bonus + mv * ppm * 2 / 3, bonus + mv * ppm * 6 / 5)
            }
        }
        val timed = mode == Mode.SCORE && (n == 15 || (n > 15 && rnd.nextDouble() < 0.5))
        if (timed) {
            val t = 60 + rnd.nextInt(4) * 15
            val pps = if (colors == 5) 230 else 170
            val ts = intArrayOf(t * pps * 3 / 5, t * pps * 11 / 10, t * pps * 8 / 5)
            return LevelDef(n, N, N, mode, 0, colors, holes, jelly, frosting, chocolate, ingredients, orders, ts, t)
        }
        return LevelDef(n, N, N, mode, mv, colors, holes, jelly, frosting, chocolate, ingredients, orders, stars)
    }

    private fun shape(n: Int, rnd: Random): Set<Int> {
        val h = HashSet<Int>()
        fun hole(r: Int, c: Int) {
            h.add(r * N + c)
        }
        if (n < 4) return h
        when (rnd.nextInt(9)) {
            1 -> for ((r, c) in listOf(0 to 0, 0 to 1, 1 to 0)) {
                hole(r, c); hole(r, 8 - c); hole(8 - r, c); hole(8 - r, 8 - c)
            }
            2 -> for (r in 0 until N) for (c in 0 until N) if (kotlin.math.abs(r - 4) + kotlin.math.abs(c - 4) > 6) hole(r, c)
            3 -> for (r in 3..5) for (c in listOf(0, 1, 7, 8)) hole(r, c)
            4 -> hole(4, 4)
            5 -> for (r in listOf(0, 1, 7, 8)) for (c in listOf(0, 1, 7, 8)) hole(r, c)
            6 -> for (r in listOf(0, 1)) for (c in 3..5) hole(r, c)
            7 -> repeat(3 + rnd.nextInt(5)) {
                val r = rnd.nextInt(N)
                val c = if (r in 2..6) rnd.nextInt(2) else rnd.nextInt(N)
                hole(r, c); hole(r, 8 - c)
            }
            8 -> for (r in 0 until N) if (r % 4 == 0) { hole(r, 0); hole(r, 8) }
        }
        return h
    }

    fun episode(n: Int) = (n - 1) / EPISODE

    private val EPISODE_NAMES = listOf(
        "Vila Caramelo", "Bosque de Chocolate", "Lago de Limonada", "Montes de Merengue", "Vale das Gomas",
        "Ilha do Algodão-Doce", "Cascata de Mel", "Castelo de Bolacha", "Pradaria de Pastilhas", "Gruta de Alcaçuz",
        "Jardim de Marshmallow", "Deserto de Açúcar", "Floresta de Chupas", "Praia de Gelado", "Cidade dos Queques",
        "Pico do Pudim", "Rio de Morango", "Templo do Caramelo", "Vulcão de Canela", "Nuvens de Baunilha"
    )

    fun episodeName(ep: Int): String {
        val base = EPISODE_NAMES[ep % EPISODE_NAMES.size]
        val lap = ep / EPISODE_NAMES.size
        return if (lap == 0) base else "$base ${lap + 1}"
    }
}
