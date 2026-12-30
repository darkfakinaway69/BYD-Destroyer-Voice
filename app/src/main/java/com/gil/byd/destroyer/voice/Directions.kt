package com.gil.byd.destroyer.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Directions never wait for a long answer (owner, 2026-12-29: Maps and the Assistant at the same time).
 *
 * Android gives a voice app one queue for all apps: a direction asked for while the Assistant read an answer came after the whole
 * answer (28 s late, measured). So navigation apps get a queue of their own: a second copy of the service, only used from here.
 * [Lanes] is what other apps are connected to; it hands every call on to the queue of the app that calls.
 */
class DirectionsService : VoiceService() { override val directions get() = true }

internal class Lanes(private val everyone: IBinder, private val isMap: (Int) -> Boolean) : Binder() {
    private val open = CountDownLatch(1)
    @Volatile private var maps: IBinder? = null
    private val lane = ConcurrentHashMap<Int, IBinder>()

    fun opened(b: IBinder?) { maps = b; open.countDown() }

    /** An app keeps its queue: its listener is registered there. */
    private fun of(uid: Int) = lane.getOrPut(uid) { if (isMap(uid)) { open.await(3, TimeUnit.SECONDS); maps ?: everyone } else everyone }

    // The queues are in this same process, so they still see who is calling.
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int) = of(getCallingUid()).transact(code, data, reply, flags)
}

/** Navigation apps: they open places on a map. */
internal fun isMapApp(ctx: Context, uid: Int): Boolean = try {
    val pm = ctx.packageManager
    pm.getPackagesForUid(uid).orEmpty().any { p ->
        MAP_NAME.containsMatchIn(p) || listOf("geo:0,0?q=x", "google.navigation:q=x").any { pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse(it)).setPackage(p), 0).isNotEmpty() }
    }
} catch (_: Exception) { false }

private val MAP_NAME = Regex("(^|[._])(maps?|waze|navi(gation|gator)?|autonavi|osmand|sygic|here)([._]|$)", RegexOption.IGNORE_CASE)

/**
 * How long an answer waits for another app's sound: a direction is over in a few seconds. A sound that is still there after [longest] ms
 * isn't one (owner, 2026-12-30: an answer stopped in the middle. It waited again before every half second of speech, 39 s for 3.6 s, measured).
 */
internal class Patience(private val longest: Long) {
    var lost = false
        private set
    private var quietSince = -1L
    /**
     * [talking]: the other sound is there now; [waited]: ms so far. False = go on speaking. Only [QUIET] ms without it count as its end:
     * our own sound is in the count of what plays, and for a moment after it starts or runs dry the two look like one.
     */
    fun wait(talking: Boolean, waited: Long, now: Long): Boolean {
        if (!talking) { if (quietSince < 0) quietSince = now; return false }
        if (quietSince >= 0 && now - quietSince >= QUIET) lost = false
        quietSince = -1
        if (waited >= longest) lost = true
        return !lost
    }
    private companion object { const val QUIET = 1_500L }
}

/** Whether another app is saying something right now: then an answer holds its breath (the two would talk through each other). */
internal class OthersTalking(ctx: Context) {
    private val audio = ctx.getSystemService(AudioManager::class.java)

    /** [mine]: our own sound is among the ones playing. */
    fun now(mine: Boolean) = try { audio.activePlaybackConfigurations.count { talks(it.audioAttributes) } - (if (mine) 1 else 0) > 0 } catch (_: Exception) { false }

    companion object {
        /** Directions. "Unknown" is what BYD's own navigation volume looks like. Never media: that is music, the radio or a podcast. */
        fun talks(a: AudioAttributes) = a.usage == AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE || a.usage == AudioAttributes.USAGE_UNKNOWN

        /** Whether what we say for [r] counts as talking too. Android's default for a voice app is media. */
        fun talks(r: SynthesisRequest): Boolean {
            @Suppress("DEPRECATION") val a = r.params?.getParcelable<AudioAttributes>("audioAttributes")
            return if (a != null) talks(a) else (r.params?.getInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC) ?: AudioManager.STREAM_MUSIC) > AudioManager.STREAM_ACCESSIBILITY
        }
    }
}
