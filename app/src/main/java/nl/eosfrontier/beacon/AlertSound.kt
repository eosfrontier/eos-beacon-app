package nl.eosfrontier.beacon

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.annotation.RawRes
import java.util.concurrent.Executors

/**
 * Plays Beacon's own sounds on the phone.
 *
 * Clips come from `/sounds/` on Beacon and are kept **in memory**, never written to a file: Play
 * Protect's install scan flagged the app as harmful while it downloaded clips into files, and the spike
 * that didn't passed (see NOTES.md). [prefetch] fetches them all ahead of time on Wi-Fi, so an alert
 * doesn't wait for a download; all of Beacon's clips together are about 7 MiB, and at most
 * [MAX_CACHE_BYTES] are kept. A clip plays as often as the alert page says (one after the other), at
 * most [MAX_PLAY_MS] in all.
 *
 * On the alarm volume a sound is heard in silent mode; on the notification volume silent mode mutes
 * it. The caller decides which (see [SilentModeSound]).
 */
object AlertSound {
    private const val MAX_PLAY_MS = 60_000L
    private const val MAX_CACHE_BYTES = 16L * 1024 * 1024
    private val main = Handler(Looper.getMainLooper())
    private val downloads = Executors.newSingleThreadExecutor()
    private val prefetcher = Executors.newSingleThreadExecutor()

    /** Clip name to its bytes, least recently used first. Guarded by itself. */
    private val clips = LinkedHashMap<String, ByteArray>(32, 0.75f, true)
    private lateinit var player: MediaPlayer
    private var playing = false
    private var playsLeft = 0
    private var generation = 0
    private val stopAfterMax = Runnable { stop() }

    /** Whether a sound is playing now. */
    val isPlaying: Boolean get() = playing

    /**
     * Plays [clip] from Beacon at [base] [repeat] times. Without a clip, or when it can't be fetched,
     * plays the bundled alarm if [fallback] is set, and nothing otherwise. Call on the main thread.
     */
    fun play(context: Context, base: String, clip: String, repeat: Int, alarm: Boolean, fallback: Boolean) {
        if (mutedByMode(clip.ifEmpty { "the fallback alarm" })) {
            return
        }
        val app = context.applicationContext
        val myTurn = ++generation
        if (clip.isEmpty()) {
            if (fallback) {
                start(app, Source.Raw(R.raw.fallback_alert), 1, alarm)
            } else {
                stop()
            }
            return
        }
        val cached = cached(clip)
        if (cached != null) {
            start(app, Source.Clip(clip, cached), repeat, alarm)
            return
        }
        stop()
        downloads.execute {
            val bytes = fetch(base, clip)
            main.post {
                if (myTurn != generation) {
                    return@post
                }
                when {
                    bytes != null -> start(app, Source.Clip(clip, bytes), repeat, alarm)
                    fallback -> start(app, Source.Raw(R.raw.fallback_alert), 1, alarm)
                }
            }
        }
    }

    /** Plays a sound bundled with the app, once. Call on the main thread. */
    fun playRaw(context: Context, @RawRes sound: Int, alarm: Boolean) {
        if (mutedByMode(context.resources.getResourceEntryName(sound))) {
            return
        }
        ++generation
        start(context.applicationContext, Source.Raw(sound), 1, alarm)
    }

    /** Whether the sound mode ([SoundMode]) leaves out sounds; then stops any and logs [what] was left out. */
    private fun mutedByMode(what: String): Boolean {
        val mode = BeaconState.soundMode.value
        if (mode.playsSound) {
            return false
        }
        ++generation
        stop()
        AppLog.log("sound", "not played: $what (${mode.label})")
        return true
    }

    /** Stops any sound. Call on the main thread. */
    fun stop() {
        main.removeCallbacks(stopAfterMax)
        if (playing) {
            try {
                player.stop()
            } catch (e: IllegalStateException) {
                // Not prepared yet; release() still frees it.
            }
            player.release()
            playing = false
        }
    }

    /** Fetches the clips that aren't in memory yet, one at a time, in the background. */
    fun prefetch(base: String, clips: Collection<String>) {
        val missing = clips.filter { it.isNotEmpty() && cached(it) == null }
        if (missing.isEmpty()) {
            return
        }
        AppLog.log("sound", "prefetching ${missing.size} clip(s)")
        prefetcher.execute {
            for (clip in missing) {
                if (cached(clip) == null) {
                    fetch(base, clip)
                }
            }
        }
    }

    /** Forgets the clips, e.g. after the address changed to another Beacon. */
    fun clearCache() {
        synchronized(clips) { clips.clear() }
    }

    private sealed interface Source {
        class Clip(val name: String, val bytes: ByteArray) : Source
        data class Raw(@RawRes val id: Int) : Source
    }

    /** Hands a clip in memory to [MediaPlayer]. */
    private class BytesSource(private val bytes: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) {
                return -1
            }
            val count = minOf(size.toLong(), bytes.size - position).toInt()
            System.arraycopy(bytes, position.toInt(), buffer, offset, count)
            return count
        }

        override fun getSize(): Long = bytes.size.toLong()

        override fun close() = Unit
    }

    private fun cached(clip: String): ByteArray? = synchronized(clips) { clips[clip] }

    /** Fetches [clip] into memory, evicting the least recently used clips over [MAX_CACHE_BYTES]. */
    private fun fetch(base: String, clip: String): ByteArray? {
        val bytes = BeaconApi.fetchClip(base, clip) ?: return null
        synchronized(clips) {
            clips[clip] = bytes
            var total = clips.values.sumOf { it.size.toLong() }
            val oldest = clips.keys.iterator()
            while (total > MAX_CACHE_BYTES && oldest.hasNext()) {
                val key = oldest.next()
                if (key != clip) {
                    total -= clips.getValue(key).size
                    oldest.remove()
                }
            }
        }
        return bytes
    }

    /** Logs what plays where, and whether the phone's sound settings will let it be heard. */
    private fun logPlay(context: Context, source: Source, plays: Int, alarm: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        val name = when (source) {
            is Source.Clip -> source.name
            is Source.Raw -> context.resources.getResourceEntryName(source.id)
        }
        val ringer = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "sound on"
        }
        val stream = if (alarm) AudioManager.STREAM_ALARM else AudioManager.STREAM_NOTIFICATION
        val heard = when {
            audio.getStreamVolume(stream) == 0 -> " (that volume is 0: not heard)"
            !alarm && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL -> " (muted by silent/vibrate)"
            else -> ""
        }
        AppLog.log("sound", "playing $name x$plays on the ${if (alarm) "alarm" else "notification"} volume, phone: $ringer$heard")
    }

    private fun start(context: Context, source: Source, repeat: Int, alarm: Boolean) {
        stop()
        val attributes = AudioAttributes.Builder()
            .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val mediaPlayer = MediaPlayer()
        try {
            mediaPlayer.setAudioAttributes(attributes)
            when (source) {
                is Source.Clip -> mediaPlayer.setDataSource(BytesSource(source.bytes))
                is Source.Raw -> context.resources.openRawResourceFd(source.id).use { fd ->
                    mediaPlayer.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                }
            }
            playsLeft = repeat.coerceIn(1, 10)
            mediaPlayer.setOnPreparedListener { it.start() }
            mediaPlayer.setOnCompletionListener { mp ->
                playsLeft--
                if (playsLeft > 0 && playing) {
                    mp.seekTo(0)
                    mp.start()
                } else {
                    stop()
                }
            }
            mediaPlayer.setOnErrorListener { _, what, extra ->
                AppLog.log("sound", "player error $what/$extra")
                stop()
                true
            }
            player = mediaPlayer
            playing = true
            mediaPlayer.prepareAsync()
            logPlay(context, source, playsLeft, alarm)
            main.postDelayed(stopAfterMax, MAX_PLAY_MS)
        } catch (e: Exception) {
            AppLog.log("sound", "could not play: ${e.javaClass.simpleName} ${e.message}")
            mediaPlayer.release()
            playing = false
        }
    }
}
