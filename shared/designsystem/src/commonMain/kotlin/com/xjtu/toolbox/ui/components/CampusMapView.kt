package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.campusmap.CampusMapData
import com.xjtu.toolbox.campusmap.CampusMaps
import com.xjtu.toolbox.campusmap.CampusPlace
import com.xjtu.toolbox.campusmap.decodePolyline
import io.github.dzhz.ui.media.RouteMap
import io.github.dzhz.ui.media.RouteMark
import io.github.dzhz.ui.theme.DzhzTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** 简图上要标的一个点：[label] 画在点旁边，[order] 非空时画成带序号的圆。 */
class MapMark(val place: CampusPlace, val label: String, val order: Int? = null)

private class MapBounds(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val k: Double,
) {
    private val cx = (minLon + maxLon) / 2
    private val cy = (minLat + maxLat) / 2

    fun scaleFor(width: Float, height: Float): Double =
        min(width / ((maxLon - minLon) * k), height / (maxLat - minLat))

    fun project(lat: Double, lon: Double, width: Float, height: Float, scale: Double) = Offset(
        (width / 2 + (lon - cx) * k * scale).toFloat(),
        (height / 2 - (lat - cy) * scale).toFloat(),
    )
}

/**
 * 校区简图（OpenStreetMap 数据，离线）：边界、道路、楼宇轮廓按类别着色，标出 [marks]，
 * [route] 为 true 时把 [marks] 按顺序连成虚线。视野框住所有标记（没有标记就整个校区）。
 */
@Composable
fun CampusMapView(
    map: CampusMapData,
    marks: List<MapMark> = emptyList(),
    route: Boolean = false,
    height: Dp = 220.dp,
    modifier: Modifier = Modifier,
) {
    val decoded = remember(map) {
        Triple(
            map.boundary.map(::decodePolyline),
            map.paths.map(::decodePolyline),
            map.places.mapNotNull { p -> p.outline.takeIf { it.isNotEmpty() }?.let { p to decodePolyline(it) } },
        )
    }
    val (boundary, paths, outlines) = decoded
    val colors = DzhzTheme.colors
    // 视野：标记的外包框（外扩 40%），没有标记就整个校区
    val bounds = remember(map, marks) {
        val pts = marks.map { it.place.lat to it.place.lon }
        val rawMinLat = if (pts.isEmpty()) map.minLat else pts.minOf { it.first }
        val rawMaxLat = if (pts.isEmpty()) map.maxLat else pts.maxOf { it.first }
        val rawMinLon = if (pts.isEmpty()) map.minLon else pts.minOf { it.second }
        val rawMaxLon = if (pts.isEmpty()) map.maxLon else pts.maxOf { it.second }
        val k = cos((rawMinLat + rawMaxLat) / 2 * PI / 180)
        val padLat = max((rawMaxLat - rawMinLat) * 0.4, 0.0012)
        val padLon = max((rawMaxLon - rawMinLon) * 0.4, 0.0012 / k)
        MapBounds(rawMinLat - padLat, rawMaxLat + padLat, rawMinLon - padLon, rawMaxLon + padLon, k)
    }
    // RouteMap 会把 attribution 放在底图下面；按实际底图区尺寸换算坐标，点位和底图轮廓严丝合缝
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    val routeMarks = remember(marks, bounds, mapSize) {
        if (mapSize.width <= 0 || mapSize.height <= 0) return@remember emptyList()
        val w = mapSize.width.toFloat()
        val h = mapSize.height.toFloat()
        val scale = bounds.scaleFor(w, h)
        marks.map { m ->
            val p = bounds.project(m.place.lat, m.place.lon, w, h, scale)
            RouteMark(
                x = (p.x / w).coerceIn(0f, 1f),
                y = (p.y / h).coerceIn(0f, 1f),
                label = m.label,
                order = m.order,
            )
        }
    }
    RouteMap(
        marks = routeMarks,
        modifier = modifier.height(height),
        route = route,
        attribution = CampusMaps.ATTRIBUTION,
    ) {
        Canvas(Modifier.matchParentSize().clipToBounds().onSizeChanged { mapSize = it }) {
            val scale = bounds.scaleFor(size.width, size.height)
            fun pathOf(line: List<Pair<Double, Double>>, close: Boolean) = Path().apply {
                line.forEachIndexed { i, (la, lo) ->
                    val pt = bounds.project(la, lo, size.width, size.height, scale)
                    if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                }
                if (close) close()
            }
            drawRect(colors.card)
            boundary.forEach { drawPath(pathOf(it, true), colors.card) }
            paths.forEach {
                drawPath(pathOf(it, false), colors.outline.copy(alpha = 0.5f), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
            }
            outlines.forEach { (p, line) -> drawPath(pathOf(line, true), placeColor(p.kind).copy(alpha = 0.55f)) }
        }
    }
}
