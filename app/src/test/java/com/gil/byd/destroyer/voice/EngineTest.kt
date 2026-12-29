package com.gil.byd.destroyer.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class EngineTest {
    @get:Rule val tmp = TemporaryFolder()

    companion object {
        /** A settings file like the real ones. */
        fun json(extra: String = "", accent: String = "en-us") = """{"audio":{"sample_rate":22050},"espeak":{"voice":"$accent"},"inference":{"noise_scale":0.667,"length_scale":1,"noise_w":0.8},$extra
            "phoneme_id_map":{"_":[0],"^":[1],"$":[2]," ":[3],"a":[14],"b":[15],"c":[16],"d":[17],"e":[18],",":[8],".":[10]}}"""
    }

    private fun why(block: () -> Unit): String { try { block() } catch (e: BadVoice) { return e.message!! }; fail("no BadVoice"); return "" }

    @Test fun soundsBecomeNumbersWithBlanksBetween() {
        assertArrayEquals(longArrayOf(1, 0, 14, 0, 15, 0, 10, 0, 2), VoiceConfig.parse(json()).numbers("a?b.".codePoints().toArray()))
    }

    @Test fun languages() {
        assertEquals("en_US", VoiceConfig.parse(json()).locale.toString())
        assertEquals("en_GB", VoiceConfig.parse(json(accent = "en-gb-x-rp")).locale.toString())
        assertEquals("de_DE", VoiceConfig.locale("de").toString()); assertEquals("es_ES", VoiceConfig.locale("es-419").toString()); assertEquals("zh_CN", VoiceConfig.locale("cmn").toString())
        assertEquals("id_ID", VoiceConfig.locale("id_ID").let { "id_" + it.country })
        assertEquals("sv_SE", VoiceConfig.parse(json(""""language":{"code":"sv_SE"},""")).locale.toString())
        for (l in listOf("en-us", "de", "es-419", "ar", "sw", "ka", "xx")) { val x = VoiceConfig.locale(l); Voices.iso3(x); Voices.country3(x) }
    }

    @Test fun speakers() {
        assertEquals(listOf("anna", "Speaker 2", "carl"), VoiceConfig.parse(json(""""num_speakers":3,"speaker_id_map":{"carl":2,"anna":0},""")).speakers)
    }

    @Test fun otherFilesAreExplained() {
        assertTrue("can't be read" in why { VoiceConfig.parse("<html>") })
        assertTrue("isn't a Piper voice" in why { VoiceConfig.parse("""{"model":1}""") })
        assertTrue("pinyin" in why { VoiceConfig.parse(json(""""phoneme_type":"pinyin",""")) })
    }

    @Test fun longSentencesAreCutAtACommaOrSpace() {
        val s = ("abcd ".repeat(50) + ", " + "abcd ".repeat(100)).codePoints().toArray()
        val parts = Pronounce.cut(s)
        assertTrue(parts.all { it.size <= Pronounce.LONGEST }); assertEquals(s.toList(), parts.flatMap { it.toList() })
        assertEquals(','.code, parts[0].last()); assertEquals(' '.code, parts[1].last())
    }

    @Test fun textIsTidied() {
        assertEquals("Turn right.", Pronounce.tidy("  <speak>Turn **right**</speak> "))
        assertEquals("Now?", Pronounce.tidy("Now?")); assertEquals("", Pronounce.tidy(" ** "))
    }

    @Test fun quietAndLoudSentencesComeOutTheSame() {
        fun tone(v: Float) = FloatArray(22050) { if (it % 8000 < 5000) v * sin(2 * PI * 200 * it / 22050).toFloat() else 0f }
        val a = Sound.even(tone(0.12f), 22050); val b = Sound.even(tone(0.6f), 22050)
        assertEquals(Sound.LOUD, Sound.loudness(a, 22050), 0.01f); assertEquals(Sound.LOUD, Sound.loudness(b, 22050), 0.01f)
        assertTrue(Sound.even(tone(0.02f).also { it[50] = 1f }, 22050).all { abs(it) < 0.97f })
    }

    @Test fun trimAndPitch() {
        val x = FloatArray(22050).also { for (i in 8000 until 12000) it[i] = 0.5f }
        assertEquals(4000 + 2 * 1102, Sound.trim(x, 22050).size); assertEquals(0, Sound.trim(FloatArray(500), 22050).size)
        assertEquals(20000, Sound.faster(FloatArray(22000) { 0.3f }, 1.1f).size); assertEquals(0.3f, Sound.faster(FloatArray(22000) { 0.3f }, 1.1f)[777], 0.001f)
    }

    @Test fun everyVoiceHasItsOwnName() {
        assertEquals("GLaDOS", Importer.free("GLaDOS", "en_US-glados-high.onnx", listOf("Amy")))
        assertEquals("GLaDOS High", Importer.free("GLaDOS", "en_US-glados-high.onnx", listOf("GLaDOS")))
        assertEquals("GLaDOS 2", Importer.free("GLaDOS", "en_US-glados-high.onnx", listOf("GLaDOS", "glados high")))
        assertEquals("My voice 2", Importer.free("My voice", "x.onnx", listOf("My voice")))
    }

    @Test fun importFindsVoicesAndTheirSettings() {
        fun f(p: String, n: Int, text: String? = null) = File(tmp.root, p).apply { parentFile!!.mkdirs(); if (text != null) writeText(text) else writeBytes(ByteArray(n)) }
        f("Download/glados_piper_medium.onnx", 1_100_000); f("Download/glados_piper_medium.onnx.json", 0, json().padEnd(300))
        f("Download/x/en_US-amy-low.onnx", 1_100_000); f("Download/x/config.json", 0, json().padEnd(300))
        f("Music/lonely.onnx", 1_100_000); f("Android/data/hidden.onnx", 1_100_000); f("Download/tiny.onnx", 10)
        val found = Importer.find(tmp.root).associateBy { it.name }
        assertEquals(setOf("GLaDOS", "Amy", "Lonely"), found.keys)
        assertEquals("glados_piper_medium.onnx.json", found["GLaDOS"]!!.settings!!.name); assertEquals("config.json", found["Amy"]!!.settings!!.name); assertNull(found["Lonely"]!!.settings)
    }
}
