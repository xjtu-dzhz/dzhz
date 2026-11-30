package com.xjtu.toolbox.game

import android.media.AudioAttributes
import android.media.SoundPool
import com.xjtu.toolbox.platform.androidPlatformContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private object AndroidGameAudio : GameAudio {
    /** 改了合成参数就加一，旧缓存文件不再被读到。 */
    private const val VERSION = 2

    @Volatile
    private var pool: SoundPool? = null

    private val ids = ConcurrentHashMap<Sfx, Int>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Synchronized
    override fun prepare() {
        if (pool != null) return
        val app = androidPlatformContext() ?: return
        val p = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        pool = p
        val dir = File(app.cacheDir, "game_sound").apply { mkdirs() }
        scope.launch {
            Sfx.entries.forEach { sfx ->
                val f = File(dir, "$VERSION-${sfx.name.lowercase()}.wav")
                if (!f.exists()) runCatching { writeWav(f, Synth.make(sfx)) }
                if (f.exists()) ids[sfx] = p.load(f.path, 1)
            }
        }
    }

    override fun play(sfx: Sfx, volume: Float, rate: Float): Int {
        val p = pool ?: run { prepare(); return 0 }
        val id = ids[sfx] ?: return 0
        return p.play(id, volume, volume, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    override fun stop(stream: Int) {
        if (stream != 0) pool?.stop(stream)
    }

    private fun writeWav(file: File, samples: FloatArray) {
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(Synth.wav(samples))
        tmp.renameTo(file)
    }
}

actual fun gameAudio(): GameAudio = AndroidGameAudio
