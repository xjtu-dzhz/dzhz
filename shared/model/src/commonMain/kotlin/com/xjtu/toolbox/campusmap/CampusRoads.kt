package com.xjtu.toolbox.campusmap

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 沿校内道路走的一条路线。[points] 从起点到终点（纬度、经度）。 */
class CampusRoute(val points: List<Pair<Double, Double>>, val meters: Int) {
    /** 按每分钟 75 米算，至少 1 分钟。 */
    val minutes: Int get() = (meters / 75.0).roundToInt().coerceAtLeast(1)
}

/**
 * 校内道路网上的最短路。
 *
 * 打包的道路是一条条折线，生成时化简掉了大部分路口的公共点，直接连起来是断的：
 * 这里把相距 [JOIN_METERS] 米以内的点和路接上，再补上两条路真正相交的地方。
 */
object CampusRoads {

    internal const val JOIN_METERS = 5.0

    /** 地点离最近的路超过这么远，就当没有路可走。 */
    private const val MAX_ACCESS_METERS = 200.0

    private val networks: Map<String, Lazy<RoadNetwork>> by lazy { CampusMaps.all.associate { map -> map.campus to lazy { RoadNetwork(map) } } }

    /** [from] 走到 [to]；附近没有路，或两头的路连不到一起时返回 null。 */
    fun route(map: CampusMapData, from: CampusPlace, to: CampusPlace): CampusRoute? =
        networks[map.campus]?.value?.route(from, to, MAX_ACCESS_METERS)
}

/** 平面上的一点，单位米。 */
private data class Spot(val x: Double, val y: Double) {
    fun to(o: Spot) = hypot(x - o.x, y - o.y)
}

internal class RoadNetwork(map: CampusMapData) {
    private val lat0 = map.minLat
    private val lon0 = map.minLon
    private val metersPerLon = METERS_PER_DEGREE * cos((map.minLat + map.maxLat) / 2 * PI / 180)

    private fun spot(lat: Double, lon: Double) = Spot((lon - lon0) * metersPerLon, (lat - lat0) * METERS_PER_DEGREE)
    private fun Spot.latLon() = Pair(lat0 + y / METERS_PER_DEGREE, lon0 + x / metersPerLon)

    private val nodes = ArrayList<Spot>()
    private val ids = HashMap<Spot, Int>()
    private val links = ArrayList<ArrayList<Pair<Int, Double>>>()

    /** 每条边只记一次。 */
    private val edges = ArrayList<Pair<Int, Int>>()

    /** 每个点属于哪一片互相走得通的路。 */
    private val areas: IntArray

    init {
        val segments = map.paths.flatMap { line -> decodePolyline(line).map { (la, lo) -> spot(la, lo) }.zipWithNext() }.filter { (a, b) -> a != b }
        val spots = segments.flatMap { listOf(it.first, it.second) }.distinct()
        // 每一段路上要断开的位置：0..1 的比例和那一点
        val cuts = List(segments.size) { ArrayList<Pair<Double, Spot>>() }
        segments.forEachIndexed { i, (a, b) ->
            for (p in spots) {
                if (p == a || p == b) continue
                val (t, foot) = foot(p, a, b)
                if (p.to(foot) <= CampusRoads.JOIN_METERS) cuts[i] += t to p
            }
            for (j in 0 until i) crossing(a, b, segments[j].first, segments[j].second)?.let { (t, u, at) ->
                cuts[i] += t to at
                cuts[j] += u to at
            }
        }
        segments.forEachIndexed { i, (a, b) ->
            (listOf(a) + cuts[i].sortedBy { it.first }.map { it.second } + b).zipWithNext().forEach { (p, q) -> connect(p, q) }
        }
        areas = IntArray(nodes.size) { -1 }
        var area = 0
        for (start in nodes.indices) {
            if (areas[start] >= 0) continue
            val stack = ArrayDeque(listOf(start))
            areas[start] = area
            while (stack.isNotEmpty()) for ((next, _) in links[stack.removeLast()]) if (areas[next] < 0) {
                areas[next] = area
                stack.addLast(next)
            }
            area++
        }
    }

    private fun idOf(p: Spot) = ids.getOrPut(p) { nodes += p; links += ArrayList<Pair<Int, Double>>(); nodes.lastIndex }

    private fun connect(p: Spot, q: Spot) {
        if (p == q) return
        val a = idOf(p)
        val b = idOf(q)
        if (links[a].any { it.first == b }) return
        val d = p.to(q)
        links[a] += b to d
        links[b] += a to d
        edges += a to b
    }

    /** [p] 到线段 ab 最近的一点，和它在 ab 上的比例。 */
    private fun foot(p: Spot, a: Spot, b: Spot): Pair<Double, Spot> {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        return t to Spot(a.x + t * dx, a.y + t * dy)
    }

    /** ab、cd 在中间相交时：各自的比例和交点。 */
    private fun crossing(a: Spot, b: Spot, c: Spot, d: Spot): Triple<Double, Double, Spot>? {
        val den = (b.x - a.x) * (d.y - c.y) - (b.y - a.y) * (d.x - c.x)
        if (abs(den) < 1e-9) return null
        val t = ((c.x - a.x) * (d.y - c.y) - (c.y - a.y) * (d.x - c.x)) / den
        val u = ((c.x - a.x) * (b.y - a.y) - (c.y - a.y) * (b.x - a.x)) / den
        if (t <= 0 || t >= 1 || u <= 0 || u >= 1) return null
        return Triple(t, u, Spot(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y)))
    }

    /** 上路的地方：从地点直着走到 [at]，它在边 [a]–[b] 上。 */
    private class Access(val at: Spot, val a: Int, val b: Int, val meters: Double)

    /** 每一片路上离 [p] 最近的上路点。 */
    private fun accessOf(p: Spot, limit: Double): Map<Int, Access> {
        val best = HashMap<Int, Access>()
        for ((a, b) in edges) {
            val at = foot(p, nodes[a], nodes[b]).second
            val d = p.to(at)
            if (d <= limit && d < (best[areas[a]]?.meters ?: Double.MAX_VALUE)) best[areas[a]] = Access(at, a, b, d)
        }
        return best
    }

    fun route(from: CampusPlace, to: CampusPlace, maxAccess: Double): CampusRoute? {
        val start = spot(from.lat, from.lon)
        val end = spot(to.lat, to.lon)
        val starts = accessOf(start, maxAccess)
        val ends = accessOf(end, maxAccess)
        val line = starts.keys.filter { it in ends }
            .mapNotNull { walk(starts.getValue(it), ends.getValue(it)) }
            .map { listOf(start) + it + end }
            .minByOrNull(::lengthOf) ?: return null
        return CampusRoute(line.map { it.latLon() }, lengthOf(line).roundToInt())
    }

    private fun lengthOf(line: List<Spot>) = line.zipWithNext { a, b -> a.to(b) }.sum()

    /** 从一个上路点走到另一个（Dijkstra；一个校区几百个点，逐个找最近的就够快）。 */
    private fun walk(s: Access, e: Access): List<Spot>? {
        if (s.a == e.a && s.b == e.b) return listOf(s.at, e.at)
        val cost = DoubleArray(nodes.size) { Double.MAX_VALUE }
        val from = IntArray(nodes.size) { -1 }
        val done = BooleanArray(nodes.size)
        cost[s.a] = s.at.to(nodes[s.a])
        cost[s.b] = s.at.to(nodes[s.b])
        while (true) {
            var at = -1
            for (i in nodes.indices) if (!done[i] && cost[i] < Double.MAX_VALUE && (at < 0 || cost[i] < cost[at])) at = i
            if (at < 0) break
            done[at] = true
            for ((next, d) in links[at]) if (cost[at] + d < cost[next]) {
                cost[next] = cost[at] + d
                from[next] = at
            }
        }
        val last = listOf(e.a, e.b).filter { cost[it] < Double.MAX_VALUE }.minByOrNull { cost[it] + nodes[it].to(e.at) } ?: return null
        val back = generateSequence(last) { from[it].takeIf { i -> i >= 0 } }.map { nodes[it] }.toList()
        return listOf(s.at) + back.reversed() + e.at
    }

    private companion object {
        const val METERS_PER_DEGREE = 111_320.0
    }
}
