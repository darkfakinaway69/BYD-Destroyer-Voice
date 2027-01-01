package com.gil.byd.destroyer.voice

import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioFormat
import android.os.IBinder
import android.os.SystemClock
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Our voices for every app on the head unit (Android's text-to-speech engine).
 *
 * Apps keep the voice's name they got when they started. So the name they get by default is "picked-<language>", which always means
 * the voice in use now: a new pick in the app is heard at once, without restarting Maps.
 */
open class VoiceService : TextToSpeechService() {
    /** The copy that only speaks for navigation apps ([DirectionsService]). */
    protected open val directions get() = false
    @Volatile private var current: Stopper? = null
    private val others by lazy { OthersTalking(this) }
    /** When the sound handed over so far has been heard. */
    private var heardAt = 0L
    /** Another app's sound that didn't end while we waited: not waited for again until it has been quiet. */
    private val patience = Patience(LONGEST_HOLD)
    private var lanes: Lanes? = null
    private var second: ServiceConnection? = null

    override fun onBind(intent: Intent?): IBinder? {
        val own = super.onBind(intent) ?: return null
        if (directions) return own
        lanes?.let { return it }
        val l = Lanes(own) { isMapApp(this, it) }.also { lanes = it }
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, b: IBinder?) = l.opened(b)
            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        if (bindService(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE).setClass(this, DirectionsService::class.java), c, BIND_AUTO_CREATE)) second = c else l.opened(null)
        return l
    }

    override fun onDestroy() { second?.let { unbindService(it) }; second = null; super.onDestroy() }

    override fun onCreate() {
        VoiceLog.init(this); Voices.init(this); Style.init(this)
        super.onCreate()
        // The first direction shouldn't wait for the voice to open.
        if (!directions) { thread(name = "voice-open") { Voices.current()?.let { Speech.prepare(this, it) } }; KeepReady.start(this) }
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val v = Voices.forLanguage(lang ?: return TextToSpeech.LANG_NOT_SUPPORTED) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        return if (!country.isNullOrEmpty() && (Voices.country3(v.locale).equals(country, true) || v.locale.country.equals(country, true))) TextToSpeech.LANG_COUNTRY_AVAILABLE
        else TextToSpeech.LANG_AVAILABLE
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?) = onIsLanguageAvailable(lang, country, variant)

    override fun onGetLanguage(): Array<String> {
        val l = Voices.current()?.locale ?: Locale.US
        return arrayOf(Voices.iso3(l), Voices.country3(l), "")
    }

    override fun onGetVoices(): List<Voice> {
        val all = Voices.list.value
        return all.map { it.locale.language }.distinct().mapNotNull { l -> Voices.forLanguage(l)?.let { android(PICKED + l, it.locale) } } + all.map { android(it.id, it.locale) }
    }

    private fun android(name: String, l: Locale) = Voice(name, l, Voice.QUALITY_HIGH, Voice.LATENCY_NORMAL, false, emptySet())

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? =
        lang?.let { Voices.forLanguage(it) }?.let { PICKED + it.locale.language }

    override fun onIsValidVoiceName(name: String?) = if (find(name) != null) TextToSpeech.SUCCESS else TextToSpeech.ERROR
    override fun onLoadVoice(name: String?) = onIsValidVoiceName(name)

    private fun find(name: String?): InstalledVoice? = when {
        name == null -> null
        name.startsWith(PICKED) -> Voices.forLanguage(name.removePrefix(PICKED))
        else -> Voices.list.value.firstOrNull { it.id == name }
    }

    override fun onStop() { current?.stop() }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        val text = request.charSequenceText?.toString().orEmpty()
        val v = find(request.voiceName) ?: Voices.forLanguage(request.language.orEmpty())
        if (v == null) { callback.error(TextToSpeech.ERROR_NOT_INSTALLED_YET); return }
        val stopper = Stopper().also { current = it }
        var begun = false
        val mine = OthersTalking.talks(request)
        val app = label(request.callerUid)
        var sent = 0f
        VoiceLog.add("$app: ${text.length} letters, ${v.name}${if (directions) ", directions" else ""}${if (mine) ", navigation volume" else ""}")
        fun begin(rate: Int): Boolean {
            hold(stopper) { mine && SystemClock.elapsedRealtime() < heardAt }
            begun = true
            return !stopper.stopped && callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1) == TextToSpeech.SUCCESS
        }
        try {
            val (ms, seconds) = Speech.say(this, text, v, rate = request.speechRate / 100f, pitch = request.pitch / 100f, stopper = stopper) { x, rate ->
                (begun || begin(rate)) && send(callback, Core.pcm(x), rate, stopper, mine) { sent += it }
            }
            if (stopper.stopped) {           // Android already knows
                VoiceLog.add("$app: cut off by the app or by its next text, after ${"%.1f".format(Locale.US, sent)} s of sound")
                Speech.note(Speech.Said(app, text, ms, sent, cut = true))
                return
            }
            if (!begun) begin(22050)         // nothing to say ("…"): finished, not failed
            callback.done()
            VoiceLog.add("$app: all of it given to Android, first sound after $ms ms, ${"%.1f".format(Locale.US, seconds)} s long")
            if (seconds > 0) Speech.note(Speech.Said(app, text, ms, seconds))
        } catch (e: Exception) {
            Log.w("Voice", "couldn't speak", e)
            VoiceLog.add("$app: couldn't speak: $e")
            Speech.note(Speech.Said(app, text, 0, 0f, e.message ?: "It didn't work"))
            callback.error(TextToSpeech.ERROR_SYNTHESIS)
        } finally { if (current === stopper) current = null }
    }

    /** An answer waits while a direction is said, and goes on where it was (what Android already has, half a second at most, is still heard). */
    private fun hold(stopper: Stopper, mine: () -> Boolean) {
        if (directions) return
        val start = SystemClock.elapsedRealtime()
        while (!stopper.stopped && SystemClock.elapsedRealtime().let { patience.wait(others.now(mine()), it - start, it) }) Thread.sleep(60)
        val held = SystemClock.elapsedRealtime() - start
        if (held > 50) VoiceLog.add("waited $held ms for another app's sound" + if (patience.lost) "; it doesn't end, so not waiting for it any more" else "")
    }

    private fun send(callback: SynthesisCallback, pcm: ByteArray, rate: Int, stopper: Stopper, mine: Boolean, sent: (Float) -> Unit): Boolean {
        val most = minOf(callback.maxBufferSize, rate / 5 * 2) and 1.inv()
        var at = 0
        while (at < pcm.size) {
            val n = minOf(most, pcm.size - at)
            if (at > 0) hold(stopper) { mine }
            if (callback.audioAvailable(pcm, at, n) != TextToSpeech.SUCCESS) return false      // stopped
            at += n
            sent(n / 2f / rate)
            heardAt = maxOf(heardAt, SystemClock.elapsedRealtime()) + n * 500L / rate
        }
        return true
    }

    private fun label(uid: Int): String = try {
        packageManager.getPackagesForUid(uid)?.firstOrNull()?.let { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }
    } catch (_: Exception) { null } ?: "Another app"

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE) { VoiceLog.add("Android is short of memory ($level)"); thread { Speech.freeMemory() } }
    }

    companion object { const val PICKED = "picked-"; private const val LONGEST_HOLD = 8_000L }
}
