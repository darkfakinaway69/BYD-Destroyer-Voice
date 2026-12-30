package com.gil.byd.destroyer.voice

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.system.Os
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The whole way from text to sound on Android, with the pronunciation library: this is the only place where
 * espeak-ng runs in a test. Writes what was said to files/spoken (32-bit float) and its times to the log
 * ("VoiceTimes"), to compare two versions of the app.
 */
class DeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    /** GLaDOS with another accent and without her own chance, so the same text always sounds the same. */
    private fun steady(accent: String): InstalledVoice {
        val glados = Voices.current()!!.folder
        val dir = File(app.cacheDir, "steady-$accent").apply { deleteRecursively(); mkdirs() }
        val json = File(glados, "voice.json").readText().replace(Regex("\"noise_scale\":\\s*[0-9.]+"), "\"noise_scale\": 0").replace(Regex("\"noise_w\":\\s*[0-9.]+"), "\"noise_w\": 0")
            .replace(Regex("(\"espeak\":\\s*\\{\\s*\"voice\":\\s*)\"[^\"]*\""), "$1\"$accent\"")
        File(dir, "voice.json").writeText(json); Os.symlink(File(glados, "voice.onnx").path, File(dir, "voice.onnx").path)
        val c = VoiceConfig.parse(json)
        assertEquals(accent, c.accent)
        return InstalledVoice("steady-$accent", accent, c.locale, c.speakers, 0, 1, dir)
    }

    @Test fun manyLanguages() {
        Voices.init(app)
        for ((accent, text) in listOf("en-us" to "In 300 meters, turn right onto Main Street. It's 24.5 degrees; Dr. Smith isn't home!", "de" to "In 300 Metern rechts abbiegen. Schöne Grüße aus München!", "es" to "¿Dónde está? En 300 metros, gira a la derecha.",
            "ru" to "Через 300 метров поверните направо.", "id" to "Dalam 300 meter, belok kanan. Terima kasih.", "cmn" to "前方三百米右转。", "th" to "เลี้ยวขวา", "en-us" to "Emoji 😀 and <b>tags</b> **here** ".repeat(12))) {
            val v = steady(accent)
            var n = 0
            Speech.say(app, text, v, style = Style(even = accent != "de")) { x, _ ->
                DataOutputStream(File(File(app.filesDir, "spoken").apply { mkdirs() }, "$accent-${text.length}-${n++}.raw").outputStream().buffered()).use { o -> x.forEach(o::writeFloat) }; true
            }
            assertTrue(accent, n > 0)
        }
    }

    /** What an import does last, and the buttons next to the play button: in every language the app has. */
    @Test fun samplesAreSpoken() {
        Voices.init(app)
        for (accent in listOf("en-us", "es", "ru", "cmn", "pt-br", "th", "id")) {
            val v = steady(accent)
            Core.tryOut(v.folder.path, Samples.of(v.locale.language), Pronounce.data(app))
            for (s in Samples.quick(v.locale.language).also { assertEquals(accent, 3, it.size) }) assertTrue("$accent $s", Speech.say(app, s, v) { _, _ -> true }.second > 0.3f)
        }
    }

    /** The voices of the app say the same things into files/heard, to listen to. JARVIS is British: an app that asks for American English gets him too when he is picked. */
    @Test fun bothVoices() {
        Voices.init(app)
        val until = SystemClock.elapsedRealtime() + 30_000
        while (Voices.list.value.none { it.id == "jarvis" } && SystemClock.elapsedRealtime() < until) Thread.sleep(100)
        val dir = File(app.filesDir, "heard").apply { deleteRecursively(); mkdirs() }
        val before = Voices.current()!!.id
        for (id in listOf("glados", "jarvis")) {
            val v = Voices.list.value.first { it.id == id }
            for ((i, s) in (Samples.quick("en") + listOf("In 300 meters, turn right.", "It's 24 degrees and sunny in London. Would you like me to open the window?",
                "Good evening. All systems are running normally, and your battery is at sixty percent.")).withIndex())
                DataOutputStream(File(dir, "$id-$i.raw").outputStream().buffered()).use { o -> Speech.say(app, s, v, style = Style()) { x, _ -> x.forEach(o::writeFloat); true } }
            Voices.pick(app, id)
            val ready = CountDownLatch(1); val done = CountDownLatch(1); var end = ""
            val tts = TextToSpeech(app, { ready.countDown() }, app.packageName)
            try {
                assertTrue(ready.await(20, TimeUnit.SECONDS))
                for (l in listOf(java.util.Locale.US, java.util.Locale.UK, java.util.Locale.ENGLISH)) {
                    assertTrue("$id $l", tts.setLanguage(l) >= TextToSpeech.LANG_AVAILABLE)
                    assertEquals("$id $l", v.locale, tts.voice.locale)
                }
                tts.setLanguage(java.util.Locale.US)
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String) {}
                    override fun onDone(id: String) { end = "done"; done.countDown() }
                    @Deprecated("") override fun onError(id: String) { end = "error"; done.countDown() }
                })
                tts.synthesizeToFile("Turn right.", null, File(dir, "$id-android.wav"), "x")
                assertTrue(done.await(20, TimeUnit.SECONDS)); assertEquals("done", end)
                assertEquals(v.name, VoiceLog.report(app).text.lines().last { "11 letters, " in it && "Voice" in it }.substringAfter("11 letters, ").substringBefore(","))
            } finally { tts.shutdown() }
        }
        Voices.pick(app, before)
    }

    /** As another app uses it: through Android, with a sentence cancelled halfway. */
    @Test fun throughAndroid() {
        val ready = CountDownLatch(1); val done = CountDownLatch(1); val ends = ConcurrentHashMap<String, String>()
        val tts = TextToSpeech(app, { ready.countDown() }, app.packageName)
        try {
            assertTrue(ready.await(20, TimeUnit.SECONDS)); assertTrue(tts.voices.any { it.name.startsWith(VoiceService.PICKED) })
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) { if (id == "long") Handler(Looper.getMainLooper()).postDelayed({ tts.speak("Turn right.", TextToSpeech.QUEUE_FLUSH, null, "short") }, 500) }
                override fun onDone(id: String) { ends[id] = "done"; if (id == "short") done.countDown() }
                override fun onStop(id: String, interrupted: Boolean) { ends[id] = "stopped" }
                @Deprecated("") override fun onError(id: String) { ends[id] = "error"; done.countDown() }
            })
            val file = File(app.filesDir, "service.wav").apply { delete() }
            tts.synthesizeToFile("Dalam 300 meter, turn left.", null, file, "file")
            tts.speak("This is a long answer. ".repeat(8), TextToSpeech.QUEUE_ADD, null, "long")
            assertTrue("$ends", done.await(60, TimeUnit.SECONDS))
            assertEquals(mapOf("file" to "done", "long" to "stopped", "short" to "done"), ends.toMap())
            assertTrue("${file.length()}", file.length() > 44_100)
        } finally { tts.shutdown() }
    }

    @Test fun times() {
        Voices.init(app); val v = Voices.current()!!
        val t0 = SystemClock.elapsedRealtimeNanos()
        Speech.prepare(app, v)
        Log.i("VoiceTimes", "open ${(SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000} ms")
        fun ms(text: String): Pair<Double, Float> { val t = SystemClock.elapsedRealtimeNanos(); val s = Speech.say(app, text, v) { _, _ -> true }.second; return (SystemClock.elapsedRealtimeNanos() - t) / 1e6 to s }
        ms("Warm up, please.")
        val short = (1..15).map { ms("In ${it * 37} meters, turn right.").first }.sorted()
        val long = (1..5).map { ms("Tomorrow at $it it will be sunny with a light wind from the south, and around ${20 + it} degrees in the afternoon near the coast.").first }.sorted()
        val again = (1..30).map { ms("In 37 meters, turn right.").first }.sorted()
        Log.i("VoiceTimes", "short %.0f ms, long %.0f ms, said before %.2f ms (each the middle one)".format(short[7], long[2], again[15]))
    }
}
