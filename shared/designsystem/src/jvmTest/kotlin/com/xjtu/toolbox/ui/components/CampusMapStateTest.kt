package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.campusmap.CampusMaps
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private object ImmediateFrameClock : MonotonicFrameClock {
    private var frameNanos = 0L
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        frameNanos += 16_000_000L
        return onFrame(frameNanos)
    }
}

class CampusMapStateTest {

    @Test
    fun `动态边界允许边缘移到未遮挡视口中心，同时不会拖飞整个校区`() {
        val map = CampusMaps.of("兴庆校区")!!
        val state = CampusMapState(map)
        state.syncLayout(Size(1080f, 2400f), nextTop = 220f, nextBottom = 420f)
        state.zoom = 3f

        val visibleCenterY = (220f + (2400f - 420f)) / 2f
        val offset = state.centerOffsetFromVisible()

        // 四个极端边缘都能居中到未被顶部/底部遮挡的区域
        for (edge in listOf(
            Offset(state.reach.left, state.reach.center.y),
            Offset(state.reach.right, state.reach.center.y),
            Offset(state.reach.center.x, state.reach.top),
            Offset(state.reach.center.x, state.reach.bottom),
        )) {
            state.center = state.bounded(edge + offset)
            val screen = state.toScreen(edge)
            assertTrue(abs(screen.x - 540f) < 1f, "edge x=$screen")
            assertTrue(abs(screen.y - visibleCenterY) < 1f, "edge y=$screen vs visibleCenterY=$visibleCenterY")
        }

        // 超大拖动会被夹住，校区不会离开未遮挡视口
        state.moveBy(Offset(100_000f, 100_000f))
        assertTrue(state.toScreen(Offset(state.reach.left, state.reach.top)).x <= 1080f * 0.8f)
        assertTrue(state.toScreen(Offset(state.reach.left, state.reach.top)).y <= 2400f - 420f)

        // NaN / Infinite 输入直接忽略
        val saved = state.center
        state.moveBy(Offset(Float.NaN, 10f))
        state.zoomAround(Offset(Float.POSITIVE_INFINITY, 0f), 2f)
        assertEquals(saved, state.center)
    }

    @Test
    fun `show 聚焦南侧边缘点时避开底部面板遮挡`() = runTest {
        val map = CampusMaps.of("兴庆校区")!!
        val state = CampusMapState(map)
        state.syncLayout(Size(1080f, 2000f), nextTop = 200f, nextBottom = 500f)

        val south = map.places.minBy { it.lat }
        withContext(ImmediateFrameClock) {
            state.show(listOf(south.lat to south.lon))
        }
        val screenY = state.toScreen(state.plane.at(south)).y
        assertTrue(screenY > 200f && screenY < 1500f, "南侧地点应落在未遮挡区域: screenY=$screenY")
    }

    @Test
    fun `MapPlane 经纬度与 Web Mercator 瓦片坐标往返精度可靠`() {
        val map = CampusMaps.of("雁塔校区")!!
        val plane = MapPlane(map)
        val place = CampusMaps.find("综合楼", "雁塔校区")!!.second
        val (lat, lon) = plane.latLon(plane.at(place))
        assertTrue(abs(lat - place.lat) < 1e-6)
        assertTrue(abs(lon - place.lon) < 1e-6)

        val z = 16
        val tx = MapPlane.slippyTileX(place.lon, z)
        val ty = MapPlane.slippyTileY(place.lat, z)
        val bounds = MapPlane.tileBoundsLatLon(z, tx, ty)
        assertTrue(place.lat in bounds.southLat..bounds.northLat, "lat outside tile bounds: $place vs $bounds")
        assertTrue(place.lon in bounds.westLon..bounds.eastLon, "lon outside tile bounds: $place vs $bounds")
    }

    @Test
    fun `默认关闭联网底图时不计算可见瓦片且不触发网络请求`() {
        assertFalse(DEFAULT_SHOW_UNDERLAY)
        val map = CampusMaps.of("兴庆校区")!!
        val state = CampusMapState(map)
        state.syncLayout(Size(1080f, 1920f))

        assertTrue(computeVisibleTiles(DEFAULT_SHOW_UNDERLAY, hasLoader = true, state = state, isDark = false, density = 2f).isEmpty())
        val enabledTiles = computeVisibleTiles(showUnderlay = true, hasLoader = true, state = state, isDark = false, density = 2f)
        assertTrue(enabledTiles.isNotEmpty() && enabledTiles.size <= MAX_VISIBLE_TILES)

        val calls = AtomicInteger(0)
        val loader = MapTileLoader { _, _, _, _ ->
            calls.incrementAndGet()
            null
        }
        val scene = ImageComposeScene(width = 360, height = 640, density = Density(1f)) {
            DzhzTheme {
                CampusMapExplorer(map = map, state = rememberCampusMapState(map), onPick = {}, tileLoader = loader)
            }
        }
        try {
            scene.render(0L)
            scene.render(16_000_000L)
        } finally {
            scene.close()
        }
        assertEquals(0, calls.get(), "默认关闭联网底图时不应发起任何瓦片请求")
    }

    @Test
    fun `TileSingleFlight 并发去重并在完成后清理状态`() = runTest {
        val singleFlight = TileSingleFlight<String>(this)
        val calls = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()

        val jobs = (1..5).map {
            async {
                singleFlight.load("d:16:1:2") {
                    calls.incrementAndGet()
                    gate.await()
                    "ok"
                }
            }
        }
        testScheduler.runCurrent()
        gate.complete(Unit)
        assertEquals(List(5) { "ok" }, jobs.awaitAll())
        assertEquals(1, calls.get())

        val second = singleFlight.load("d:16:1:2") {
            calls.incrementAndGet()
            "ok2"
        }
        assertEquals("ok2", second)
        assertEquals(2, calls.get())

        val failed = singleFlight.load("err-key") {
            error("boom")
        }
        assertNull(failed)
        assertEquals("recovered", singleFlight.load("err-key") { "recovered" })
    }

    @Test
    fun `周边矢量层不会撑大校区初始构图与 reach 边界`() {
        val map = CampusMaps.of("兴庆校区")!!
        assertTrue(map.outerMainPaths.isNotEmpty() && map.outerParks.isNotEmpty())
        val state = CampusMapState(map)
        // reach 仅包裹核心校区与 map.places，不会扩展到 700m 外的周边矢量缓冲
        assertTrue(state.reach.left >= -250f, "reach.left=${state.reach.left}")
        assertTrue(state.reach.top >= -250f, "reach.top=${state.reach.top}")
        assertTrue(state.reach.right <= state.plane.size.width + 250f, "reach.right=${state.reach.right}")
        assertTrue(state.reach.bottom <= state.plane.size.height + 250f, "reach.bottom=${state.reach.bottom}")
    }
}
