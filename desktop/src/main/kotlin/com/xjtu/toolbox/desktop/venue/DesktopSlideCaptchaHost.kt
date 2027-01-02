package com.xjtu.toolbox.desktop.venue

import com.xjtu.toolbox.venue.SliderResult
import com.xjtu.toolbox.venue.TrackPoint
import com.xjtu.toolbox.venue.encodeSlideResult

/** 见 [encodeSlideResult]（桌面测试沿用这个名字）。 */
internal fun encodeDesktopSlideResult(
    serverSliderHeight: Int,
    offsetXPx: Float,
    cumulativeYPx: Float,
    displayWidthPx: Float,
    dragStartTime: Long,
    dragEndTime: Long,
    trackPoints: List<TrackPoint>,
): SliderResult = encodeSlideResult(
    serverSliderHeight, offsetXPx, cumulativeYPx, displayWidthPx, dragStartTime, dragEndTime, trackPoints,
)
