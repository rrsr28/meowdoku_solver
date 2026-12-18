import dev.meowdoku.overlay.*
import java.io.File
import java.nio.ByteBuffer

fun main(args: Array<String>) {
    var pass = 0
    val files = File(args[0]).listFiles()!!.filter { it.name.endsWith(".bin") }.sortedBy { it.name }
    for (f in files) {
        val b = ByteBuffer.wrap(f.readBytes()).asIntBuffer()
        val w = b.get(); val h = b.get()
        val px = IntArray(w * h); b.get(px)
        val n = b.get()
        val want = IntArray(n * n); b.get(want)
        val lockedCount = b.get()
        val wantLocked = (0 until lockedCount).map { b.get() }.toSet()
        try {
            val t0 = System.nanoTime()
            val board = BoardReader.read(px, w, h)
            val ms = (System.nanoTime() - t0) / 1_000_000
            val pairs = board.regions.indices.map { board.regions[it] to want[it] }.toSet()
            val ok = board.n == n && pairs.size == n && board.locked == wantLocked
            val sol = Solver.solve(board.n, board.regions, board.locked)
            if (ok && sol.isNotEmpty()) pass++
            if (!ok || sol.isEmpty() || f.name.startsWith("real")) {
                println("${f.name}: n=${board.n}/$n partition=${pairs.size} locked=${board.locked.sorted()}/${wantLocked.sorted()} solutions=${sol.size} ${ms}ms")
            }
            if (f.name.startsWith("real")) {
                println("regions: " + board.regions.toList().chunked(n).joinToString(" | ") { it.joinToString("") })
                println("solution: " + sol.firstOrNull()?.sorted()?.map { "r${it / n + 1}c${it % n + 1}" })
            }
        } catch (e: Exception) {
            println("${f.name}: ${e.javaClass.simpleName} ${e.message}")
        }
    }
    println("$pass/${files.size} passed")
}
