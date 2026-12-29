package com.gil.byd.destroyer.voice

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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class EngineTest {
    @get:Rule val tmp = TemporaryFolder()

    companion object {
        /** A settings file like the real ones. */
        fun json(extra: String = "", accent: String = "en-us") = """{"audio":{"sample_rate":22050},"espeak":{"voice":"$accent"},"inference":{"noise_scale":0.667,"length_scale":1,"noise_w":0.8},$extra
            "phoneme_id_map":{"_":[0],"^":[1],"$":[2]," ":[3],"a":[14],"b":[15],"c":[16],"d":[17],"e":[18],",":[8],".":[10]}}"""
    }

    private fun locale(accent: String) = VoiceConfig.parse(json(accent = accent)).locale
    private fun why(block: () -> Unit): String { try { block() } catch (e: BadVoice) { return e.message!! }; fail("no BadVoice"); return "" }

    /** The parts themselves are tested in Rust (rust/src, "cargo test"); here it's what comes through to Kotlin. */
    @Test fun languages() {
        assertEquals("en_US", VoiceConfig.parse(json()).locale.toString())
        assertEquals("en_GB", VoiceConfig.parse(json(accent = "en-gb-x-rp")).locale.toString())
        assertEquals("de_DE", locale("de").toString()); assertEquals("es_ES", locale("es-419").toString()); assertEquals("zh_CN", locale("cmn").toString())
        assertEquals("id_ID", locale("id_ID").let { "id_" + it.country })
        assertEquals("sv_SE", VoiceConfig.parse(json(""""language":{"code":"sv_SE"},""")).locale.toString())
        for (l in listOf("en-us", "de", "es-419", "ar", "sw", "ka", "xx")) { val x = locale(l); Voices.iso3(x); Voices.country3(x) }
    }

    @Test fun speakers() {
        assertEquals(listOf("anna", "Speaker 2", "carl"), VoiceConfig.parse(json(""""num_speakers":3,"speaker_id_map":{"carl":2,"anna":0},""")).speakers)
    }

    @Test fun otherFilesAreExplained() {
        assertTrue("can't be read" in why { VoiceConfig.parse("<html>") })
        assertTrue("isn't a Piper voice" in why { VoiceConfig.parse("""{"model":1}""") })
        assertTrue("pinyin" in why { VoiceConfig.parse(json(""""phoneme_type":"pinyin",""")) })
    }

    private fun free(name: String, file: String, taken: List<String>) = Core.free(name, file, taken.toTypedArray())

    @Test fun everyVoiceHasItsOwnName() {
        assertEquals("GLaDOS", free("GLaDOS", "en_US-glados-high.onnx", listOf("Amy")))
        assertEquals("GLaDOS High", free("GLaDOS", "en_US-glados-high.onnx", listOf("GLaDOS")))
        assertEquals("GLaDOS 2", free("GLaDOS", "en_US-glados-high.onnx", listOf("GLaDOS", "glados high")))
        assertEquals("My voice 2", free("My voice", "x.onnx", listOf("My voice")))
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
