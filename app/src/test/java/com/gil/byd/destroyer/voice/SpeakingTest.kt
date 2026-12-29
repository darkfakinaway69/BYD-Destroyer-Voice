package com.gil.byd.destroyer.voice

import ai.onnxruntime.OrtEnvironment
import android.app.Application
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * The real GLaDOS voice in the Rust core, on a computer. The pronunciation library is only there for Android, so she reads letters
 * here: gibberish, but everything after the pronunciation is the real thing. Without her files (not in git) these are skipped.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SpeakingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var voice: InstalledVoice
    private val plain = Style(even = false)

    companion object {
        /** ONNX Runtime for this computer, out of its own package. */
        val library: File? by lazy {
            val os = System.getProperty("os.name")
            val name = when { os.startsWith("Windows") -> "win-x64/onnxruntime.dll"; os == "Linux" -> "linux-x64/libonnxruntime.so"; else -> return@lazy null }
            val f = File.createTempFile("onnxruntime", "." + name.substringAfterLast('.')).apply { deleteOnExit() }
            OrtEnvironment::class.java.getResourceAsStream("/ai/onnxruntime/native/$name")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            f
        }
        /** Without the voice's own chance: the same text always sounds the same. */
        fun json(folder: File) = File(folder, "voice.json").readText().replace(Regex("\"phoneme_type\":\\s*\"[a-z]+\",?"), "").replaceFirst("{", """{"phoneme_type":"text",""")
            .replace(Regex("\"noise_scale\":\\s*[0-9.]+"), "\"noise_scale\": 0").replace(Regex("\"noise_w\":\\s*[0-9.]+"), "\"noise_w\": 0")
    }

    @Before fun open() {
        val glados = File("src/main/assets/voices/glados")
        assumeTrue(File(glados, "voice.onnx").exists() && library != null)
        System.setProperty("ort.file", library!!.path)
        val text = json(glados)
        val folder = tmp.newFolder()
        File(folder, "voice.json").writeText(text); File(glados, "voice.onnx").copyTo(File(folder, "voice.onnx"))
        val c = VoiceConfig.parse(text)
        voice = InstalledVoice(folder.name, "GLaDOS", c.locale, c.speakers, 0, 1, folder)
    }

    private fun say(text: String, style: Style = plain, stopper: Stopper = Stopper(), rate: Float = 1f): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        Speech.say(app, text, voice, style = style, rate = rate, stopper = stopper) { x, r -> assertEquals(22050, r); out += x; true }
        return out
    }

    @Test fun speaks() {
        val x = say("In three hundred meters, turn right.").single()
        assertTrue("${x.size}", x.size > 22050 && x.all { abs(it) <= 1f } && Core.loudness(x, 0, x.size, 22050) > 0.02f)
        assertArrayEquals(x, say("In three hundred meters, turn right.").single(), 0f)       // kept
        val even = say("In three hundred meters, turn right.", Style()).single()
        assertEquals(0.18f, Core.loudness(even, 0, even.size, 22050), 0.02f)
        assertTrue(say("In three hundred meters, turn right.", rate = 2f).single().size < x.size * 0.75)
        assertEquals(x.size.toDouble(), say("In three hundred meters, turn right.", Style(pitch = 1.2f, even = false)).single().size.toDouble(), x.size * 0.12)
        assertEquals(0, say(" … ").size)
        assertEquals(2 * x.size, Core.pcm(x).size)
    }

    @Test fun longTextsComeInPieces() = assertTrue(say("one two three four five, ".repeat(30)).size >= 2)

    @Test fun stopsInTheMiddleOfASentence() {
        say("Warm up.")
        val s = Stopper()
        val text = "a rather long sentence without an end ".repeat(8)
        val t0 = System.nanoTime(); say(text); val whole = System.nanoTime() - t0
        thread { Thread.sleep(whole / 4_000_000); s.stop() }
        val t1 = System.nanoTime(); val got = say(text.replace("rather", "really"), stopper = s); val cut = System.nanoTime() - t1
        assertTrue("whole $whole, stopped $cut", got.isEmpty() && cut < whole)
        assertEquals(0, say("Hello", stopper = s).size)
        assertEquals(1, say("Hello").size)      // the next one speaks again
    }

    /** Maps cancels a direction that still waits for the Assistant's sentence: Android must not wait too. */
    @Test fun stoppingNeverWaits() {
        say("Warm up.")
        val t0 = System.nanoTime(); say("a rather long sentence without an end ".repeat(8)); val whole = System.nanoTime() - t0
        val busy = thread { say("a really long sentence without an end ".repeat(8)) }
        Thread.sleep(whole / 8_000_000)
        val s = Stopper()
        val waits = thread { assertEquals(0, say("Turn right.", stopper = s).size) }
        Thread.sleep(whole / 8_000_000)
        val t1 = System.nanoTime(); s.stop(); val took = System.nanoTime() - t1
        assertTrue("whole $whole, stop $took", took < whole / 8)
        busy.join(); waits.join()
    }

    /** Maps and the Assistant at the same time, while Android asks for memory back and the pick changes. */
    @Test fun manyAtOnce() {
        val done = AtomicInteger()
        val all = List(4) { n -> thread { repeat(6) { i -> say("Number $n $i"); done.incrementAndGet() } } } + thread { repeat(20) { Speech.freeMemory(); Speech.forget(voice.id); Thread.sleep(20) } }
        all.forEach { it.join() }
        assertEquals(24, done.get())
    }

    @Test fun brokenFilesAreExplained() {
        Core.tryOut(voice.folder.path, "Hello", "")
        val f = tmp.newFolder(); File(voice.folder, "voice.json").copyTo(File(f, "voice.json")); File(f, "voice.onnx").writeBytes(ByteArray(2_000_000))
        try { Core.tryOut(f.path, "Hello", ""); fail() } catch (e: BadVoice) { assertTrue(e.message!!, "can't be opened" in e.message!!) }
        try { say("x", stopper = Stopper().also { File(voice.folder, "voice.json").delete() }); fail() } catch (e: IllegalStateException) { assertTrue(e.message!!, "can't be read" in e.message!!) }
    }
}
