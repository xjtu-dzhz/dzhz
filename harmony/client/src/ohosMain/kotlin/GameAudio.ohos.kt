@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xjtu.toolbox.game

import com.xjtu.toolbox.harmony.atNativeBoundary
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.AudioKit.OHAudio.*
import platform.posix.memcpy
import platform.posix.memset

actual fun gameAudio(): GameAudio = OhosGameAudio

/** One bounded buffer per renderer. The OHAudio write callback never calls Compose or the host bridge. */
private class Playback(val pcm: ByteArray) {
    private var position = 0
    val drained = CompletableDeferred<Unit>()

    fun fill(dst: COpaquePointer, bytes: Int) {
        val count = minOf(bytes, pcm.size - position)
        if (count < bytes) memset(dst, 0, bytes.convert())
        if (count > 0) {
            pcm.usePinned { memcpy(dst, it.addressOf(position), count.convert()) }
            position += count
        } else if (!drained.isCompleted) {
            drained.complete(Unit)
        }
    }
}

private suspend fun playBuffer(pcm: ByteArray) {
    val voice = Playback(pcm)
    val ref = StableRef.create(voice)
    var renderer: CPointer<OH_AudioRenderer>? = null
    try {
        memScoped {
            val builder = alloc<CPointerVar<OH_AudioStreamBuilder>>()
            if (OH_AudioStreamBuilder_Create(builder.ptr, AUDIOSTREAM_TYPE_RENDERER) != AUDIOSTREAM_SUCCESS) return
            val b = builder.value ?: return
            try {
                if (OH_AudioStreamBuilder_SetSamplingRate(b, Synth.SAMPLE_RATE) != AUDIOSTREAM_SUCCESS ||
                    OH_AudioStreamBuilder_SetChannelCount(b, 1) != AUDIOSTREAM_SUCCESS ||
                    OH_AudioStreamBuilder_SetSampleFormat(b, AUDIOSTREAM_SAMPLE_S16LE) != AUDIOSTREAM_SUCCESS ||
                    OH_AudioStreamBuilder_SetRendererInfo(b, AUDIOSTREAM_USAGE_GAME) != AUDIOSTREAM_SUCCESS) return
                if (OH_AudioStreamBuilder_SetRendererWriteDataCallback(b, staticCFunction { _, data, buffer, size ->
                        if (data == null || buffer == null || size <= 0) AUDIO_DATA_CALLBACK_RESULT_INVALID
                        else atNativeBoundary(AUDIO_DATA_CALLBACK_RESULT_INVALID) {
                            data.asStableRef<Playback>().get().fill(buffer, size)
                            AUDIO_DATA_CALLBACK_RESULT_VALID
                        }
                    }, ref.asCPointer()) != AUDIOSTREAM_SUCCESS) return
                val result = alloc<CPointerVar<OH_AudioRenderer>>()
                if (OH_AudioStreamBuilder_GenerateRenderer(b, result.ptr) != AUDIOSTREAM_SUCCESS) return
                renderer = result.value ?: return
            } finally {
                OH_AudioStreamBuilder_Destroy(b)
            }
        }
        currentCoroutineContext().ensureActive()
        if (OH_AudioRenderer_Start(renderer) != AUDIOSTREAM_SUCCESS) return
        // An interrupted output device can stop requesting samples without a final callback.
        withTimeoutOrNull(1_000L + pcm.size * 500L / Synth.SAMPLE_RATE) {
            voice.drained.await()
            delay(100) // Keep the last queued output buffers alive until presentation.
        }
    } finally {
        renderer?.let {
            OH_AudioRenderer_Stop(it)
            OH_AudioRenderer_Release(it)
        }
        ref.dispose()
    }
}

internal object OhosGameAudio : GameAudio {
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val streams = linkedMapOf<Int, Job>()
    private val policy = HarmonyGameAudioPolicy()
    private var bank: Deferred<Map<Sfx, FloatArray>>? = null
    private var next = 0

    private fun apply(action: HarmonyGameAudioPolicy.Action) {
        when (action) {
            HarmonyGameAudioPolicy.Action.NONE -> Unit
            HarmonyGameAudioPolicy.Action.CANCEL_STREAMS -> cancelStreams()
            HarmonyGameAudioPolicy.Action.RELEASE_ALL -> releaseAll()
        }
    }

    private fun cancelStreams() {
        streams.values.forEach { it.cancel() }
        streams.clear()
    }

    private fun releaseAll() {
        cancelStreams()
        bank?.cancel()
        bank = null
    }

    private fun pruneCompletedStreams() {
        streams.entries.removeAll { it.value.isCompleted }
    }

    // GameSound and the lifecycle binding run on main. Synthesis and renderer setup stay off main.
    fun acquirePage() = apply(policy.acquirePage())
    fun releasePage() = apply(policy.releasePage())
    fun setAppForeground(visible: Boolean) = apply(policy.setForeground(visible))
    fun detach() = apply(policy.detach())

    override fun prepare() {
        // Preload whenever a game route holds a lease, even if the page is not yet RESUMED during push.
        if (policy.canPrepare && bank == null) {
            bank = worker.async { Sfx.entries.associateWith { ensureActive(); Synth.make(it) } }
        }
    }

    override fun play(sfx: Sfx, volume: Float, rate: Float): Int {
        if (!policy.canPlay || !volume.isFinite() || !rate.isFinite()) return 0
        prepare()
        val samples = bank ?: return 0
        pruneCompletedStreams()
        if (streams.size >= 6) stop(streams.keys.first())
        val id = ++next
        streams[id] = worker.launch {
            val source = samples.await().getValue(sfx)
            val pcm = Synth.pcm16(resample(source, rate.coerceIn(0.5f, 2f)), volume.coerceIn(0f, 1f))
            ensureActive()
            playBuffer(pcm)
        }
        return id
    }

    override fun stop(stream: Int) { streams.remove(stream)?.cancel() }
}
