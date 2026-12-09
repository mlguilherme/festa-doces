package pt.mlguilherme.festadoces

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import kotlin.random.Random

class EngineSimTest {

    private class Stat {
        var plays = 0
        var wins = 0
        var moves = 0
        var score = 0L
        var stars = 0
    }

    @Test
    fun simulateLevels() {
        val byMode = HashMap<String, Stat>()
        val byBand = sortedMapOf<Int, Stat>()
        val rnd = Random(1)
        for (n in (1..300) + (1000..1010) + (2990..3000)) {
            val def = LevelGen.create(n)
            repeat(4) { trial ->
                val e = Engine(def, n * 31L + trial)
                if (trial == 3) e.placeStart(bomb = true, combo = true)
                var guard = 0
                var used = 0
                while (!e.won && !e.lost) {
                    if (e.awaitingChoice) {
                        if (rnd.nextBoolean()) e.chooseFinish() else e.chooseContinue()
                    }
                    // Timed levels: assume a player takes about 2.5 s per move.
                    if (e.idle && e.timed) e.tick(2.5f)
                    if (e.idle) {
                        val moves = e.allMoves()
                        assertTrue("sem jogadas no nível $n", moves.isNotEmpty())
                        val combos = moves.filter { (a, b) -> e.cells[a].candy!!.special || e.cells[b].candy!!.special }
                        val m = if (combos.isNotEmpty() && rnd.nextDouble() < 0.7) combos.random(rnd) else moves.random(rnd)
                        assertTrue(e.trySwap(m.first, m.second))
                        used++
                    }
                    e.step()
                    if (++guard > 300_000) fail("ciclo infinito no nível $n")
                }
                val modeKey = if (def.timeLimit > 0) "TEMPO" else def.mode.name
                for (s in listOf(byMode.getOrPut(modeKey) { Stat() }, byBand.getOrPut((n - 1) / 50 * 50 + 1) { Stat() })) {
                    s.plays++
                    if (e.won) s.wins++
                    s.moves += used
                    s.score += e.score
                    s.stars += e.stars()
                }
            }
        }
        val out = StringBuilder()
        fun line(name: String, s: Stat) = out.append(
            "%-12s plays=%4d win=%3d%% ppm=%5d stars=%.2f%n".format(
                name, s.plays, s.wins * 100 / s.plays, if (s.moves > 0) (s.score / s.moves).toInt() else 0, s.stars.toDouble() / s.plays
            )
        )
        byMode.forEach { (m, s) -> line(m, s) }
        byBand.forEach { (b, s) -> line("nivel $b+", s) }
        File("build/sim.txt").writeText(out.toString())
    }
}
