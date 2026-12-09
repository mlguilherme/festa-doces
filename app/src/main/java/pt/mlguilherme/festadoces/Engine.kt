package pt.mlguilherme.festadoces

import kotlin.math.abs
import kotlin.random.Random

enum class EvType { IDLE, INVALID, CLEAR, FALL, SHUFFLE, SPREAD, CONVERT, GOAL, WON, LOST }

/** Something destroyed on the board; color < 0 marks non-candy things (see constants in Engine). */
class Dead(val r: Int, val c: Int, val color: Int, val kind: Kind)
class Beam(val r: Int, val c: Int, val horizontal: Boolean)
class Ring(val r: Int, val c: Int, val radius: Int)
class Bolt(val r1: Int, val c1: Int, val r2: Int, val c2: Int)
class Floater(val r: Float, val c: Float, val points: Int, val color: Int)

class Ev(val type: EvType) {
    val dead = ArrayList<Dead>()
    val beams = ArrayList<Beam>()
    val rings = ArrayList<Ring>()
    val bolts = ArrayList<Bolt>()
    val floats = ArrayList<Floater>()
    var cascade = 0
    var created = 0
    var collected = 0
    var timeBonus = 0
    var big = false
}

class Order(val color: Int, val need: Int) {
    var got = 0
}

class Engine(val def: LevelDef, seed: Long = System.nanoTime()) {

    companion object {
        const val DEAD_FROSTING = -2
        const val DEAD_CHOCOLATE = -3
        const val DEAD_INGREDIENT = -4
        const val DEAD_BOMB = -1
        private const val MAX_FINALE_ROUNDS = 40
    }

    private enum class Phase { IDLE, SWAP_BACK, SWAPPED, MATCH, FALL, SETTLE, GOAL, FINALE_CONVERT, FINALE_FIRE, WON, LOST }

    val rows = def.rows
    val cols = def.cols
    val cells = Array(rows * cols) { Cell() }
    private val rnd = Random(seed)

    var score = 0
        private set
    var movesLeft = def.moves
        private set
    var timeLeft = def.timeLimit.toFloat()
        private set
    val timed get() = def.timeLimit > 0
    var ingredientsCollected = 0
        private set
    private var ingredientsSpawned = 0
    val orders = def.orders.map { Order(it.first, it.second) }
    var finale = false
        private set
    var freeSwitch = false

    /** True once the player chose to keep playing after reaching the goal. */
    var playOn = false
        private set
    private var goalAnnounced = false

    private var phase = Phase.IDLE
    private var cascade = 0
    private var spreadPending = false
    private var swapA = -1
    private var swapB = -1
    private var finaleRounds = 0
    private val exitRow = IntArray(cols) { -1 }
    private val topRow = IntArray(cols) { -1 }

    val idle get() = phase == Phase.IDLE
    val busy get() = phase != Phase.IDLE && phase != Phase.WON && phase != Phase.LOST && phase != Phase.GOAL
    val awaitingChoice get() = phase == Phase.GOAL
    val won get() = phase == Phase.WON
    val lost get() = phase == Phase.LOST

    init {
        for (i in cells.indices) {
            val cell = cells[i]
            cell.hole = i in def.holes
            cell.jelly = def.jelly[i] ?: 0
            cell.frosting = def.frosting[i] ?: 0
            cell.chocolate = i in def.chocolate
        }
        for (c in 0 until cols) {
            for (r in 0 until rows) if (!cells[r * cols + c].hole) {
                if (topRow[c] < 0) topRow[c] = r
                exitRow[c] = r
            }
        }
        for (r in 0 until rows) for (c in 0 until cols) {
            val cell = cells[r * cols + c]
            if (cell.hole || cell.blocked) continue
            var color: Int
            do {
                color = rnd.nextInt(def.colors)
            } while ((c >= 2 && colorAt(r, c - 1) == color && colorAt(r, c - 2) == color) ||
                (r >= 2 && colorAt(r - 1, c) == color && colorAt(r - 2, c) == color))
            cell.candy = Candy(color).also { it.vr = r.toFloat(); it.vc = c.toFloat() }
        }
        if (def.mode == Mode.INGREDIENTS) {
            val tops = (0 until cols).filter { c ->
                val r = topRow[c]
                r >= 0 && r != exitRow[c] && !cells[r * cols + c].blocked
            }
            if (tops.isNotEmpty()) {
                val c = tops[rnd.nextInt(tops.size)]
                cells[topRow[c] * cols + c].candy = Candy(rnd.nextInt(2), Kind.INGREDIENT).also {
                    it.vr = topRow[c].toFloat(); it.vc = c.toFloat()
                }
                ingredientsSpawned = 1
            }
        }
        if (findMove() == null) shuffle()
    }

    // ---------------- queries ----------------

    fun cell(r: Int, c: Int) = cells[r * cols + c]

    private fun colorAt(r: Int, c: Int): Int {
        val cell = cells[r * cols + c]
        if (cell.hole || cell.blocked) return -1
        val k = cell.candy ?: return -1
        return if (k.matchable) k.color else -1
    }

    private fun movable(i: Int): Boolean {
        val cell = cells[i]
        return !cell.hole && !cell.blocked && cell.candy != null
    }

    fun jellyLeft() = cells.count { it.jelly > 0 }

    fun goalReached(): Boolean = when (def.mode) {
        Mode.SCORE -> score >= def.stars[0]
        Mode.JELLY -> jellyLeft() == 0
        Mode.INGREDIENTS -> ingredientsCollected >= def.ingredients
        Mode.ORDERS -> orders.all { it.got >= it.need }
    }

    fun stars(): Int = maxOf(if (won) 1 else 0, def.stars.count { score >= it })

    private fun outOfTurns() = if (timed) timeLeft <= 0f else movesLeft <= 0

    /** Advances the clock of timed levels; the view calls it every frame while not paused. */
    fun tick(dt: Float) {
        if (!timed || finale || phase == Phase.WON || phase == Phase.LOST || phase == Phase.GOAL || timeLeft <= 0f) return
        timeLeft = maxOf(0f, timeLeft - dt)
        if (timeLeft <= 0f && phase == Phase.IDLE) phase = Phase.SETTLE
    }

    /** After the goal: ends the level now; remaining moves/time become the final bonus. */
    fun chooseFinish() {
        if (phase != Phase.GOAL && phase != Phase.IDLE) return
        if (timed) {
            // Every 5 seconds left becomes one bonus striped candy.
            movesLeft = (timeLeft / 5f).toInt()
            timeLeft = 0f
        }
        finale = true
        phase = Phase.FINALE_CONVERT
    }

    fun chooseContinue() {
        if (phase != Phase.GOAL) return
        playOn = true
        phase = Phase.SETTLE
    }

    fun addTime(seconds: Int) {
        timeLeft += seconds
        if (phase == Phase.LOST) phase = Phase.SETTLE
    }

    private fun matchAt(i: Int): Boolean {
        val r = i / cols
        val c = i % cols
        val col = colorAt(r, c)
        if (col < 0) return false
        var a = c
        while (a > 0 && colorAt(r, a - 1) == col) a--
        var b = c
        while (b < cols - 1 && colorAt(r, b + 1) == col) b++
        if (b - a >= 2) return true
        a = r
        while (a > 0 && colorAt(a - 1, c) == col) a--
        b = r
        while (b < rows - 1 && colorAt(b + 1, c) == col) b++
        return b - a >= 2
    }

    private fun isCombo(a: Int, b: Int): Boolean {
        val x = cells[a].candy ?: return false
        val y = cells[b].candy ?: return false
        if (x.kind == Kind.INGREDIENT || y.kind == Kind.INGREDIENT) return false
        return x.kind == Kind.BOMB || y.kind == Kind.BOMB || (x.special && y.special)
    }

    private fun swapCells(a: Int, b: Int) {
        val t = cells[a].candy
        cells[a].candy = cells[b].candy
        cells[b].candy = t
    }

    fun allMoves(): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (r in 0 until rows) for (c in 0 until cols) {
            val a = r * cols + c
            if (!movable(a)) continue
            for ((dr, dc) in listOf(0 to 1, 1 to 0)) {
                val r2 = r + dr
                val c2 = c + dc
                if (r2 >= rows || c2 >= cols) continue
                val b = r2 * cols + c2
                if (!movable(b)) continue
                if (isCombo(a, b)) {
                    out.add(a to b); continue
                }
                swapCells(a, b)
                val ok = matchAt(a) || matchAt(b)
                swapCells(a, b)
                if (ok) out.add(a to b)
            }
        }
        return out
    }

    fun findMove(): Pair<Int, Int>? = allMoves().firstOrNull()

    // ---------------- player actions ----------------

    /** Starts a swap. Returns false if the swap is not allowed at all. */
    fun trySwap(a: Int, b: Int): Boolean {
        if (phase != Phase.IDLE) return false
        val ra = a / cols; val ca = a % cols; val rb = b / cols; val cb = b % cols
        if (abs(ra - rb) + abs(ca - cb) != 1) return false
        if (!movable(a) || !movable(b)) return false
        swapCells(a, b)
        swapA = a
        swapB = b
        val valid = freeSwitch || isCombo(a, b) || matchAt(a) || matchAt(b)
        if (!valid) {
            phase = Phase.SWAP_BACK
            return true
        }
        if (freeSwitch) {
            freeSwitch = false
        } else {
            if (!timed) movesLeft--
            spreadPending = cells.any { it.chocolate }
        }
        cascade = 0
        phase = Phase.SWAPPED
        return true
    }

    fun hammer(i: Int): Ev? {
        if (phase != Phase.IDLE) return null
        val cell = cells[i]
        if (cell.hole) return null
        val k = cell.candy
        if (!cell.blocked && (k == null || k.kind == Kind.INGREDIENT)) return null
        cascade = 1
        val b = Blast()
        b.add(i)
        val ev = apply(b, emptySet(), emptyList())
        ev.rings.add(Ring(i / cols, i % cols, 0))
        phase = Phase.FALL
        return ev
    }

    fun addMoves(n: Int) {
        movesLeft += n
        if (phase == Phase.LOST) phase = Phase.SETTLE
    }

    // ---------------- resolution loop ----------------

    fun step(): Ev {
        while (true) {
            when (phase) {
                Phase.IDLE, Phase.GOAL, Phase.WON, Phase.LOST -> return Ev(EvType.IDLE)
                Phase.SWAP_BACK -> {
                    swapCells(swapA, swapB)
                    swapA = -1; swapB = -1
                    phase = Phase.IDLE
                    return Ev(EvType.INVALID)
                }
                Phase.SWAPPED -> {
                    if (isCombo(swapA, swapB)) {
                        val ev = comboSwap()
                        swapA = -1; swapB = -1
                        phase = Phase.FALL
                        return ev
                    }
                    phase = Phase.MATCH
                }
                Phase.MATCH -> {
                    val armedEv = fireArmed()
                    if (armedEv != null) {
                        swapA = -1; swapB = -1
                        phase = Phase.FALL
                        return armedEv
                    }
                    val ev = matchStep()
                    swapA = -1; swapB = -1
                    if (ev != null) {
                        phase = Phase.FALL
                        return ev
                    }
                    phase = Phase.SETTLE
                }
                Phase.FALL -> {
                    val col = collectIngredients()
                    if (col != null) return col
                    if (gravity()) return Ev(EvType.FALL)
                    phase = Phase.MATCH
                }
                Phase.SETTLE -> {
                    if (finale) {
                        phase = Phase.FINALE_FIRE
                        continue
                    }
                    if (spreadPending) {
                        spreadPending = false
                        val ev = spreadChocolate()
                        if (ev != null) return ev
                    }
                    if (goalReached()) {
                        if (!goalAnnounced && !outOfTurns()) {
                            goalAnnounced = true
                            phase = Phase.GOAL
                            return Ev(EvType.GOAL)
                        }
                        if (!playOn || outOfTurns()) {
                            finale = true
                            phase = Phase.FINALE_CONVERT
                            continue
                        }
                    }
                    if (outOfTurns()) {
                        phase = Phase.LOST
                        return Ev(EvType.LOST)
                    }
                    if (findMove() == null) {
                        if (!shuffle()) {
                            phase = Phase.LOST
                            return Ev(EvType.LOST)
                        }
                        phase = Phase.MATCH
                        return Ev(EvType.SHUFFLE)
                    }
                    cascade = 0
                    phase = Phase.IDLE
                    return Ev(EvType.IDLE)
                }
                Phase.FINALE_CONVERT -> {
                    if (movesLeft > 0) {
                        val normals = cells.indices.filter {
                            val k = cells[it].candy
                            k != null && k.kind == Kind.NORMAL && !cells[it].blocked
                        }
                        movesLeft--
                        score += 3000
                        val ev = Ev(EvType.CONVERT)
                        if (normals.isNotEmpty()) {
                            val i = normals[rnd.nextInt(normals.size)]
                            val k = cells[i].candy!!
                            k.kind = if (rnd.nextBoolean()) Kind.STRIPED_H else Kind.STRIPED_V
                            k.scale = 0.3f
                            ev.floats.add(Floater((i / cols).toFloat(), (i % cols).toFloat(), 3000, k.color))
                        }
                        return ev
                    }
                    phase = Phase.FINALE_FIRE
                }
                Phase.FINALE_FIRE -> {
                    val specials = cells.indices.filter { cells[it].candy?.special == true && !cells[it].blocked }
                    if (specials.isEmpty() || finaleRounds >= MAX_FINALE_ROUNDS) {
                        phase = Phase.WON
                        return Ev(EvType.WON)
                    }
                    finaleRounds++
                    cascade = maxOf(cascade, 1)
                    val b = Blast()
                    specials.forEach { b.add(it) }
                    val ev = apply(b, emptySet(), emptyList())
                    phase = Phase.FALL
                    return ev
                }
            }
        }
    }

    // ---------------- matches ----------------

    private fun fireArmed(): Ev? {
        val idx = cells.indices.filter { cells[it].candy?.armed == true && !cells[it].blocked }
        if (idx.isEmpty()) return null
        cascade = maxOf(cascade, 1)
        val b = Blast()
        idx.forEach { b.add(it) }
        return apply(b, emptySet(), emptyList())
    }

    /** Pre-level boosters: turns random normal candies into specials. */
    fun placeStart(bomb: Boolean, combo: Boolean) {
        val normals = cells.indices.filter { cells[it].candy?.kind == Kind.NORMAL && !cells[it].blocked }.shuffled(rnd).toMutableList()
        fun take(kind: Kind) {
            val i = normals.removeFirstOrNull() ?: return
            val k = cells[i].candy!!
            k.kind = kind
            if (kind == Kind.BOMB) k.color = -1
            k.scale = 0.2f
        }
        if (bomb) take(Kind.BOMB)
        if (combo) {
            take(if (rnd.nextBoolean()) Kind.STRIPED_H else Kind.STRIPED_V)
            take(Kind.WRAPPED)
        }
    }

    private class Run(val cells: List<Int>, val horizontal: Boolean)
    private class Creation(val pos: Int, val color: Int, val kind: Kind)

    private fun findRuns(): List<Run> {
        val runs = ArrayList<Run>()
        for (r in 0 until rows) {
            var c = 0
            while (c < cols) {
                val col = colorAt(r, c)
                var e = c + 1
                if (col >= 0) while (e < cols && colorAt(r, e) == col) e++
                if (col >= 0 && e - c >= 3) runs.add(Run((c until e).map { r * cols + it }, true))
                c = e
            }
        }
        for (c in 0 until cols) {
            var r = 0
            while (r < rows) {
                val col = colorAt(r, c)
                var e = r + 1
                if (col >= 0) while (e < rows && colorAt(e, c) == col) e++
                if (col >= 0 && e - r >= 3) runs.add(Run((r until e).map { it * cols + c }, false))
                r = e
            }
        }
        return runs
    }

    private fun matchStep(): Ev? {
        val runs = findRuns()
        if (runs.isEmpty()) return null
        cascade++
        // Group runs that share cells (L / T shapes).
        val parent = IntArray(runs.size) { it }
        fun find(x: Int): Int {
            var y = x
            while (parent[y] != y) y = parent[y]
            return y
        }
        val owner = HashMap<Int, Int>()
        runs.forEachIndexed { ri, run ->
            for (i in run.cells) {
                val o = owner[i]
                if (o == null) owner[i] = ri else parent[find(ri)] = find(o)
            }
        }
        val groups = runs.indices.groupBy { find(it) }.values.map { idx -> idx.map { runs[it] } }

        val b = Blast()
        val matched = HashSet<Int>()
        val creations = ArrayList<Creation>()
        val ev = Ev(EvType.CLEAR)
        for (g in groups) {
            val gCells = LinkedHashSet<Int>()
            g.forEach { gCells.addAll(it.cells) }
            val color = cells[gCells.first()].candy!!.color
            val longest = g.maxByOrNull { it.cells.size }!!
            val hasH = g.any { it.horizontal }
            val hasV = g.any { !it.horizontal }
            val kind = when {
                longest.cells.size >= 5 -> Kind.BOMB
                hasH && hasV -> Kind.WRAPPED
                longest.cells.size == 4 -> if (longest.horizontal) Kind.STRIPED_V else Kind.STRIPED_H
                else -> null
            }
            val pos = when {
                swapB in gCells -> swapB
                swapA in gCells -> swapA
                kind == Kind.WRAPPED -> {
                    val hc = g.filter { it.horizontal }.flatMap { it.cells }.toSet()
                    g.filter { !it.horizontal }.flatMap { it.cells }.firstOrNull { it in hc } ?: longest.cells[longest.cells.size / 2]
                }
                else -> longest.cells[longest.cells.size / 2]
            }
            if (kind != null) creations.add(Creation(pos, if (kind == Kind.BOMB) -1 else color, kind))
            matched.addAll(gCells)
            gCells.forEach { b.add(it) }
            val base = when (kind) {
                Kind.BOMB, Kind.WRAPPED -> 200
                Kind.STRIPED_H, Kind.STRIPED_V -> 120
                else -> 60 + (gCells.size - 3) * 20
            }
            val pts = base * cascade
            score += pts
            ev.floats.add(Floater((pos / cols).toFloat(), (pos % cols).toFloat(), pts, color))
        }
        apply(b, matched, creations, ev)
        return ev
    }

    // ---------------- blasts ----------------

    private inner class Blast {
        val clear = LinkedHashSet<Int>()
        val fired = HashSet<Int>()
        val beams = ArrayList<Beam>()
        val rings = ArrayList<Ring>()
        val bolts = ArrayList<Bolt>()
        val armed = ArrayList<Pair<Int, Int>>()

        fun add(i: Int) {
            if (i < 0 || i >= cells.size || cells[i].hole) return
            if (!clear.add(i)) return
            val k = cells[i].candy ?: return
            if (k.special && !cells[i].blocked && fired.add(i)) fire(i, k)
        }

        fun row(r: Int) {
            if (r in 0 until rows) for (c in 0 until cols) add(r * cols + c)
        }

        fun col(c: Int) {
            if (c in 0 until cols) for (r in 0 until rows) add(r * cols + c)
        }

        fun area(i: Int, rad: Int) {
            val r0 = i / cols
            val c0 = i % cols
            for (r in r0 - rad..r0 + rad) for (c in c0 - rad..c0 + rad) {
                if (r in 0 until rows && c in 0 until cols) add(r * cols + c)
            }
        }

        fun colorAll(color: Int, from: Int, convert: Kind? = null) {
            val targets = cells.indices.filter {
                val k = cells[it].candy
                k != null && k.matchable && k.color == color && !cells[it].blocked
            }
            for (t in targets) {
                bolts.add(Bolt(from / cols, from % cols, t / cols, t % cols))
                if (convert != null) {
                    val k = cells[t].candy!!
                    k.kind = if (convert == Kind.STRIPED_H) (if (rnd.nextBoolean()) Kind.STRIPED_H else Kind.STRIPED_V) else convert
                }
            }
            targets.forEach { add(it) }
        }

        fun fire(i: Int, k: Candy) {
            val r = i / cols
            val c = i % cols
            when (k.kind) {
                Kind.STRIPED_H -> {
                    beams.add(Beam(r, c, true)); row(r)
                }
                Kind.STRIPED_V -> {
                    beams.add(Beam(r, c, false)); col(c)
                }
                Kind.WRAPPED -> {
                    rings.add(Ring(r, c, 1)); area(i, 1)
                    if (!k.armed) armed.add(i to k.color)
                }
                Kind.BOMB -> {
                    val counts = IntArray(def.colors)
                    for (cell in cells) {
                        val x = cell.candy
                        if (x != null && x.matchable && !cell.blocked && x.color in 0 until def.colors) counts[x.color]++
                    }
                    val best = counts.indices.maxByOrNull { counts[it] } ?: 0
                    colorAll(best, i)
                }
                else -> {}
            }
        }
    }

    private fun comboSwap(): Ev {
        cascade = 1
        val pa = swapA
        val pb = swapB
        val x = cells[pa].candy!!
        val y = cells[pb].candy!!
        val b = Blast()
        val ev = Ev(EvType.CLEAR)
        ev.big = true
        b.fired.add(pa)
        b.fired.add(pb)
        val r = pb / cols
        val c = pb % cols
        when {
            x.kind == Kind.BOMB && y.kind == Kind.BOMB -> {
                b.rings.add(Ring(r, c, 9))
                for (i in cells.indices) b.add(i)
            }
            x.kind == Kind.BOMB || y.kind == Kind.BOMB -> {
                val bombPos = if (x.kind == Kind.BOMB) pa else pb
                val otherPos = if (bombPos == pa) pb else pa
                val other = cells[otherPos].candy!!
                when {
                    other.striped -> {
                        b.fired.remove(otherPos)
                        b.colorAll(other.color, bombPos, Kind.STRIPED_H)
                    }
                    other.kind == Kind.WRAPPED -> {
                        b.fired.remove(otherPos)
                        b.colorAll(other.color, bombPos, Kind.WRAPPED)
                    }
                    else -> {
                        ev.big = false
                        b.colorAll(other.color, bombPos)
                    }
                }
                b.add(bombPos)
                b.add(otherPos)
            }
            x.striped && y.striped -> {
                b.beams.add(Beam(r, c, true)); b.beams.add(Beam(r, c, false))
                b.add(pa); b.add(pb)
                b.row(r); b.col(c)
            }
            x.kind == Kind.WRAPPED && y.kind == Kind.WRAPPED -> {
                b.rings.add(Ring(r, c, 2))
                b.add(pa); b.add(pb)
                b.area(pb, 2)
            }
            else -> {
                for (d in -1..1) {
                    b.beams.add(Beam(r + d, c, true)); b.beams.add(Beam(r, c + d, false))
                }
                b.add(pa); b.add(pb)
                for (d in -1..1) {
                    b.row(r + d); b.col(c + d)
                }
            }
        }
        apply(b, emptySet(), emptyList(), ev)
        return ev
    }

    private fun apply(b: Blast, matched: Set<Int>, creations: List<Creation>, ev: Ev = Ev(EvType.CLEAR)): Ev {
        ev.cascade = cascade
        ev.beams.addAll(b.beams)
        ev.rings.addAll(b.rings)
        ev.bolts.addAll(b.bolts)
        val hit = LinkedHashSet<Int>()
        var effectPts = 0
        for (i in b.clear) {
            val cell = cells[i]
            if (cell.hole) continue
            if (cell.blocked) {
                hit.add(i); continue
            }
            val k = cell.candy ?: continue
            if (k.kind == Kind.INGREDIENT) continue
            ev.dead.add(Dead(i / cols, i % cols, if (k.kind == Kind.BOMB) DEAD_BOMB else k.color, k.kind))
            cell.candy = null
            if (k.bonusTime > 0 && timeLeft > 0f) {
                timeLeft += k.bonusTime
                ev.timeBonus += k.bonusTime
            }
            if (k.matchable) orders.firstOrNull { it.color == k.color && it.got < it.need }?.let { it.got++ }
            if (cell.jelly > 0) {
                cell.jelly--
                score += 1000
                ev.floats.add(Floater((i / cols).toFloat(), (i % cols).toFloat(), 1000, -1))
            }
            if (i !in matched) effectPts += 60 * cascade
            for (nb in neighbors(i)) if (cells[nb].blocked) hit.add(nb)
        }
        for (i in hit) {
            val cell = cells[i]
            if (cell.chocolate) {
                cell.chocolate = false
                spreadPending = false
                ev.dead.add(Dead(i / cols, i % cols, DEAD_CHOCOLATE, Kind.NORMAL))
            } else if (cell.frosting > 0) {
                cell.frosting--
                ev.dead.add(Dead(i / cols, i % cols, DEAD_FROSTING, Kind.NORMAL))
            }
            score += 100
        }
        for (cr in creations) {
            val cell = cells[cr.pos]
            if (cell.candy != null || cell.blocked) continue
            cell.candy = Candy(cr.color, cr.kind).also {
                it.vr = (cr.pos / cols).toFloat(); it.vc = (cr.pos % cols).toFloat(); it.scale = 0.2f
            }
            ev.created++
        }
        for ((pos, color) in b.armed) {
            val cell = cells[pos]
            if (cell.hole || cell.blocked || cell.candy != null) continue
            cell.candy = Candy(color, Kind.WRAPPED).also {
                it.armed = true; it.vr = (pos / cols).toFloat(); it.vc = (pos % cols).toFloat()
            }
        }
        if (effectPts > 0) {
            score += effectPts
            val src = b.beams.firstOrNull()?.let { it.r to it.c }
                ?: b.rings.firstOrNull()?.let { it.r to it.c }
                ?: b.bolts.firstOrNull()?.let { it.r1 to it.c1 }
                ?: (b.clear.first() / cols to b.clear.first() % cols)
            ev.floats.add(Floater(src.first.toFloat(), src.second.toFloat(), effectPts, -1))
        }
        if (ev.dead.size >= 15 || b.rings.any { it.radius >= 2 }) ev.big = true
        return ev
    }

    private fun neighbors(i: Int): List<Int> {
        val r = i / cols
        val c = i % cols
        val out = ArrayList<Int>(4)
        if (r > 0) out.add(i - cols)
        if (r < rows - 1) out.add(i + cols)
        if (c > 0) out.add(i - 1)
        if (c < cols - 1) out.add(i + 1)
        return out
    }

    // ---------------- gravity ----------------

    private fun newCandy(): Candy {
        if (def.mode == Mode.INGREDIENTS && ingredientsSpawned < def.ingredients) {
            val onBoard = cells.count { it.candy?.kind == Kind.INGREDIENT }
            if (onBoard < 2 && (onBoard == 0 || rnd.nextDouble() < 0.08)) {
                ingredientsSpawned++
                return Candy(rnd.nextInt(2), Kind.INGREDIENT)
            }
        }
        if (timed && rnd.nextDouble() < 0.04 && cells.count { (it.candy?.bonusTime ?: 0) > 0 } < 2) {
            return Candy(rnd.nextInt(def.colors)).also { it.bonusTime = 5 }
        }
        return Candy(rnd.nextInt(def.colors))
    }

    private fun gravity(): Boolean {
        var movedAny = false
        val spawned = IntArray(cols)
        while (true) {
            var changed = false
            for (c in 0 until cols) {
                for (r in rows - 1 downTo 0) {
                    val cell = cells[r * cols + c]
                    if (cell.hole || cell.blocked || cell.candy != null) continue
                    var r2 = r - 1
                    var source = -1
                    var open = true
                    while (r2 >= 0) {
                        val up = cells[r2 * cols + c]
                        if (up.hole) {
                            r2--; continue
                        }
                        if (up.blocked) {
                            open = false; break
                        }
                        if (up.candy != null) {
                            source = r2; break
                        }
                        r2--
                    }
                    if (source >= 0) {
                        cell.candy = cells[source * cols + c].candy
                        cells[source * cols + c].candy = null
                        changed = true
                    } else if (open) {
                        spawned[c]++
                        cell.candy = newCandy().also {
                            it.vr = (topRow[c] - spawned[c]).toFloat()
                            it.vc = c.toFloat()
                        }
                        changed = true
                    }
                }
            }
            if (!changed) {
                // Cells under blockers are refilled diagonally.
                loop@ for (r in rows - 1 downTo 1) for (c in 0 until cols) {
                    val cell = cells[r * cols + c]
                    if (cell.hole || cell.blocked || cell.candy != null) continue
                    for (dc in if (rnd.nextBoolean()) intArrayOf(-1, 1) else intArrayOf(1, -1)) {
                        val c2 = c + dc
                        if (c2 !in 0 until cols) continue
                        val src = cells[(r - 1) * cols + c2]
                        val below = cells[r * cols + c2]
                        val belowFull = below.hole || below.blocked || below.candy != null
                        if (!src.hole && !src.blocked && src.candy != null && belowFull) {
                            cell.candy = src.candy
                            src.candy = null
                            changed = true
                            break@loop
                        }
                    }
                }
            }
            if (!changed) break
            movedAny = true
        }
        return movedAny
    }

    private fun collectIngredients(): Ev? {
        if (def.mode != Mode.INGREDIENTS) return null
        var ev: Ev? = null
        for (c in 0 until cols) {
            val r = exitRow[c]
            if (r < 0) continue
            val cell = cells[r * cols + c]
            val k = cell.candy ?: continue
            if (k.kind != Kind.INGREDIENT) continue
            cell.candy = null
            ingredientsCollected++
            score += 10000
            val e = ev ?: Ev(EvType.CLEAR).also { ev = it }
            e.dead.add(Dead(r, c, DEAD_INGREDIENT, Kind.INGREDIENT))
            e.floats.add(Floater(r.toFloat(), c.toFloat(), 10000, -1))
            e.collected++
        }
        return ev
    }

    private fun spreadChocolate(): Ev? {
        val targets = HashSet<Int>()
        for (i in cells.indices) {
            if (!cells[i].chocolate) continue
            for (nb in neighbors(i)) {
                val cell = cells[nb]
                val k = cell.candy
                if (!cell.hole && !cell.blocked && k != null && k.kind != Kind.INGREDIENT && k.kind != Kind.BOMB) targets.add(nb)
            }
        }
        if (targets.isEmpty()) return null
        val t = targets.toList()[rnd.nextInt(targets.size)]
        cells[t].candy = null
        cells[t].chocolate = true
        return Ev(EvType.SPREAD).also { it.dead.add(Dead(t / cols, t % cols, DEAD_CHOCOLATE, Kind.NORMAL)) }
    }

    /** Rearranges candies so that no match exists and at least one move is possible. */
    fun shuffle(): Boolean {
        val idx = cells.indices.filter { movable(it) && cells[it].candy!!.kind != Kind.INGREDIENT }
        if (idx.size < 3) return false
        val candies = idx.map { cells[it].candy!! }
        repeat(300) {
            val s = candies.shuffled(rnd)
            idx.forEachIndexed { j, i -> cells[i].candy = s[j] }
            if (findRuns().isEmpty() && findMove() != null) return true
        }
        repeat(300) {
            for (i in idx) {
                val k = cells[i].candy!!
                if (k.kind == Kind.NORMAL) k.color = rnd.nextInt(def.colors)
            }
            if (findRuns().isEmpty() && findMove() != null) return true
        }
        return findMove() != null
    }
}
