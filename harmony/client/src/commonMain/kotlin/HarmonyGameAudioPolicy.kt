package com.xjtu.toolbox.game

/**
 * Pure state machine governing HarmonyOS game audio eligibility and resource lifetime.
 *
 * - [activePages] reference-counts open game routes including the lobby so entering the lobby
 *   preloads the sound bank and pushing/popping a game keeps it warm.
 * - [appForeground] pauses playback eligibility when the host moves to the background, cancelling
 *   in-flight streams without tearing down the bank while a game route remains active.
 * - Dropping [activePages] to zero or calling [detach] cancels all streams and releases the bank.
 */
internal class HarmonyGameAudioPolicy {
    enum class Action {
        NONE,
        CANCEL_STREAMS,
        RELEASE_ALL,
    }

    private var activePages: Int = 0
    private var appForeground: Boolean = true

    val canPrepare: Boolean
        get() = activePages > 0

    val canPlay: Boolean
        get() = activePages > 0 && appForeground

    val pageCount: Int
        get() = activePages

    val isForeground: Boolean
        get() = appForeground

    fun acquirePage(): Action {
        activePages++
        return Action.NONE
    }

    fun releasePage(): Action {
        if (activePages <= 0) return Action.NONE
        activePages--
        return if (activePages == 0) Action.RELEASE_ALL else Action.NONE
    }

    fun setForeground(foreground: Boolean): Action {
        if (appForeground == foreground) return Action.NONE
        appForeground = foreground
        return if (!foreground && activePages > 0) Action.CANCEL_STREAMS else Action.NONE
    }

    fun detach(): Action {
        activePages = 0
        appForeground = false
        return Action.RELEASE_ALL
    }
}
