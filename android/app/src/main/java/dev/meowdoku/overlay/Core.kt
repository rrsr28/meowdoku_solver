package dev.meowdoku.overlay

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Plain Kotlin only (no Android classes) so it can be tested on a laptop. */

class Cell(val x: Double, val y: Double, val s: Double) // top-left corner and side, in image pixels

class Board(
    val n: Int,
    val regions: IntArray,      // n*n region ids, 0 until n
    val cells: List<Cell>,      // n*n cell boxes
    val locked: Set<Int>,       // cells that already hold a cat (index = row * n + col)
)

class BoardNotFound(message: String) : Exception(message)

object Solver {
    /** Up to [limit] solutions, each a list of cell indexes (row * n + col). */
    fun solve(n: Int, regions: IntArray, locked: Collection<Int>, limit: Int = 2): List<List<Int>> {
        val total = n * n
        val units = ArrayList<IntArray>()
        for (k in 0 until n) units.add(IntArray(n) { k * n + it })              // rows
        for (k in 0 until n) units.add(IntArray(n) { it * n + k })              // columns
        for (k in 0 until n) units.add((0 until total).filter { regions[it] == k }.toIntArray())
        val unitsOf = Array(total) { i -> intArrayOf(i / n, n + i % n, 2 * n + regions[i]) }
        val conflicts = Array(total) { a ->
            BooleanArray(total) { b ->
                val ar = a / n; val ac = a % n; val br = b / n; val bc = b % n
                ar == br || ac == bc || regions[a] == regions[b] || (abs(ar - br) <= 1 && abs(ac - bc) <= 1)
            }
        }

        val placed = ArrayList<Int>()
        val found = ArrayList<List<Int>>()

        fun place(open: BooleanArray, done: BooleanArray, x: Int) {
            for (y in 0 until total) if (conflicts[x][y]) open[y] = false
            for (u in unitsOf[x]) done[u] = true
        }

        val open0 = BooleanArray(total) { true }
        val done0 = BooleanArray(units.size)
        for (x in locked) {
            if (!open0[x]) return emptyList()
            place(open0, done0, x)
            placed.add(x)
        }

        fun search(open: BooleanArray, done: BooleanArray) {
            var best = -1
            var bestCount = Int.MAX_VALUE
            for (u in units.indices) {            // MRV: unit with the fewest legal cells
                if (done[u]) continue
                var count = 0
                for (x in units[u]) if (open[x]) count++
                if (count == 0) return
                if (count < bestCount) { bestCount = count; best = u }
            }
            if (best < 0) { found.add(placed.toList()); return }
            for (x in units[best]) {
                if (found.size >= limit) return
                if (!open[x]) continue
                val nextOpen = open.copyOf()
                val nextDone = done.copyOf()
                place(nextOpen, nextDone, x)
                placed.add(x)
                search(nextOpen, nextDone)
                placed.removeAt(placed.size - 1)
            }
        }
        search(open0, done0)
        return found
    }
}

object BoardReader {
    private class Tile(val cx: Double, val cy: Double, val s: Double)
    private class Axis(val first: Double, val pitch: Double, val n: Int)

    /** [px] holds ARGB pixels, row by row. */
    fun read(px: IntArray, w: Int, h: Int): Board {
        val (xAxis, yAxis, s) = gridFrom(findTiles(px, w, h))
        val n = xAxis.n
        val cells = ArrayList<Cell>()
        val colors = ArrayList<DoubleArray>()
        val locked = HashSet<Int>()

        for (r in 0 until n) for (c in 0 until n) {
            val x = xAxis.first + c * xAxis.pitch - s / 2
            val y = yAxis.first + r * yAxis.pitch - s / 2
            val ring = ArrayList<DoubleArray>()
            val centre = ArrayList<DoubleArray>()
            var v = 0.02
            while (v < 1) {
                var u = 0.02
                while (u < 1) {
                    val ix = max(0, min(w - 1, (x + u * s).toInt()))
                    val iy = max(0, min(h - 1, (y + v * s).toInt()))
                    val p = px[iy * w + ix]
                    val depth = min(min(u, v), min(1 - u, 1 - v))
                    if (depth > 0.07 && depth < 0.17) ring.add(lab(p))
                    else if (depth > 0.25) centre.add(lab(p))
                    u += 0.025
                }
                v += 0.025
            }
            val color = DoubleArray(3) { k -> median(ring.map { it[k] }) }
            val icon = centre.filter { dist(it, color) > 20 }
            // A cat is dark or multicoloured. A thin white X mark is not.
            val notWhite = icon.filter { !(it[0] > 85 && hypot(it[1], it[2]) < 15) }
            if (icon.size > centre.size * 0.3 && notWhite.size > centre.size * 0.15) locked.add(r * n + c)
            colors.add(color)
            cells.add(Cell(x, y, s))
        }
        return Board(n, cluster(colors, n), cells, locked)
    }

    // Coloured square tiles: connected blobs of saturated pixels, roughly square.
    private fun findTiles(px: IntArray, w: Int, h: Int): List<Tile> {
        val total = w * h
        val on = BooleanArray(total)
        for (i in 0 until total) {
            val p = px[i]
            val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
            on[i] = max(r, max(g, b)) - min(r, min(g, b)) > 35
        }
        val id = IntArray(total)
        val stack = IntArray(total)
        val tiles = ArrayList<Tile>()
        var label = 0
        for (start in 0 until total) {
            if (!on[start] || id[start] != 0) continue
            label++
            id[start] = label
            var top = 0
            stack[top++] = start
            var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            while (top > 0) {
                val p = stack[--top]
                val x = p % w; val y = p / w
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                if (x > 0 && on[p - 1] && id[p - 1] == 0) { id[p - 1] = label; stack[top++] = p - 1 }
                if (x < w - 1 && on[p + 1] && id[p + 1] == 0) { id[p + 1] = label; stack[top++] = p + 1 }
                if (y > 0 && on[p - w] && id[p - w] == 0) { id[p - w] = label; stack[top++] = p - w }
                if (y < h - 1 && on[p + w] && id[p + w] == 0) { id[p + w] = label; stack[top++] = p + w }
            }
            val bw = x1 - x0 + 1
            val bh = y1 - y0 + 1
            val ratio = bw.toDouble() / bh
            if (bw < w * 0.045 || bw > w * 0.27 || ratio < 0.88 || ratio > 1.14) continue
            // The tile's outer ring must be solid; the centre may hold an icon.
            var hit = 0
            val steps = 20
            for (j in 0 until steps) {
                val t = 0.2 + 0.6 * j / (steps - 1)
                val samples = arrayOf(doubleArrayOf(t, 0.1), doubleArrayOf(t, 0.9), doubleArrayOf(0.1, t), doubleArrayOf(0.9, t))
                for (q in samples) {
                    val sx = (x0 + q[0] * bw).toInt()
                    val sy = (y0 + q[1] * bh).toInt()
                    if (id[sy * w + sx] == label) hit++
                }
            }
            if (hit > steps * 4 * 0.8) tiles.add(Tile(x0 + bw / 2.0, y0 + bh / 2.0, (bw + bh) / 2.0))
        }
        return tiles
    }

    private fun gridFrom(tiles: List<Tile>): Triple<Axis, Axis, Double> {
        var group: List<Tile> = emptyList()
        for (t in tiles) {
            val g = tiles.filter { abs(it.s - t.s) < t.s * 0.1 }
            if (g.size > group.size) group = g
        }
        if (group.size < 8) throw BoardNotFound("No puzzle grid found. Open a level so the full board is visible.")
        val s = median(group.map { it.s })

        fun axis(pick: (Tile) -> Double): Axis {
            val values = group.map(pick).sorted()
            val lines = ArrayList<MutableList<Double>>()
            lines.add(mutableListOf(values[0]))
            for (i in 1 until values.size) {
                if (values[i] - values[i - 1] > s * 0.5) lines.add(mutableListOf(values[i]))
                else lines.last().add(values[i])
            }
            val centres = lines.map { median(it) }
            val steps = (1 until centres.size).map { centres[it] - centres[it - 1] }.filter { it < s * 1.6 }
            if (steps.isEmpty()) throw BoardNotFound("No puzzle grid found. Open a level so the full board is visible.")
            val pitch = median(steps)
            val n = ((centres.last() - centres.first()) / pitch).roundToInt() + 1
            return Axis(centres.first(), (centres.last() - centres.first()) / (n - 1), n)
        }

        val xAxis = axis { it.cx }
        val yAxis = axis { it.cy }
        if (xAxis.n != yAxis.n || xAxis.n < 4 || xAxis.n > 14) {
            throw BoardNotFound("The board reads as ${xAxis.n} by ${yAxis.n}. Close any popup and try again.")
        }
        return Triple(xAxis, yAxis, s)
    }

    // Complete-linkage clustering of the cell colours into exactly k regions.
    private fun cluster(colors: List<DoubleArray>, k: Int): IntArray {
        val count = colors.size
        val groups = Array(count) { mutableListOf(it) }
        val d = Array(count) { i -> DoubleArray(count) { j -> dist(colors[i], colors[j]) } }
        val alive = (0 until count).toMutableList()
        while (alive.size > k) {
            var bi = -1; var bj = -1; var best = Double.MAX_VALUE
            for (a in alive.indices) for (b in a + 1 until alive.size) {
                val i = alive[a]; val j = alive[b]
                if (d[i][j] < best) { best = d[i][j]; bi = i; bj = j }
            }
            groups[bi].addAll(groups[bj])
            alive.remove(bj)
            for (i in alive) {
                val m = max(d[bi][i], d[bj][i])
                d[bi][i] = m; d[i][bi] = m
            }
        }
        val labels = IntArray(count)
        alive.forEachIndexed { label, g -> groups[g].forEach { labels[it] = label } }
        return labels
    }

    private fun median(values: List<Double>): Double = values.sorted()[values.size / 2]

    private fun dist(a: DoubleArray, b: DoubleArray) = hypot(hypot(a[0] - b[0], a[1] - b[1]), a[2] - b[2])

    private fun lab(p: Int): DoubleArray {
        fun lin(v: Int): Double {
            val c = v / 255.0
            return if (c > 0.04045) ((c + 0.055) / 1.055).pow(2.4) else c / 12.92
        }
        fun f(t: Double) = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116
        val r = lin((p shr 16) and 255); val g = lin((p shr 8) and 255); val b = lin(p and 255)
        val x = f((0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.9505)
        val y = f(0.2126 * r + 0.7152 * g + 0.0722 * b)
        val z = f((0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.089)
        return doubleArrayOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }
}
