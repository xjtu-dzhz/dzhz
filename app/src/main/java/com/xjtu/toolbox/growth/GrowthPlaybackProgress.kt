package com.xjtu.toolbox.growth

/** 只累计连续的一倍速播放；时钟与位置由播放器提供，便于验证暂停和延迟采样。 */
internal class GrowthPlaybackProgress(initialSeconds: Double, private val totalSeconds: Double) {
    var seconds = initialSeconds.coerceIn(0.0, totalSeconds); private set
    private var position = (seconds * 1000).toLong()
    private var tick = 0L
    private var playing = false

    fun resume(positionMs: Long, now: Long) {
        position = positionMs; tick = now; playing = true
    }

    fun sample(positionMs: Long, now: Long, isPlaying: Boolean): Double {
        val elapsed = (now - tick).coerceAtLeast(0)
        val distance = positionMs - position
        if (playing && distance >= 0 && distance <= elapsed * 1.25 + 250 && position <= seconds * 1000 + 1000) {
            seconds = maxOf(seconds, positionMs / 1000.0).coerceAtMost(totalSeconds)
        }
        position = positionMs; tick = now; playing = isPlaying
        return seconds
    }

    fun discontinuity(oldPosition: Long, newPosition: Long, now: Long, isPlaying: Boolean) {
        sample(oldPosition, now, false)
        position = newPosition; tick = now; playing = isPlaying
    }
}
