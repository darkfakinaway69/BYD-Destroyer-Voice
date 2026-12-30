package com.gil.byd.destroyer.voice

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

/** The app's own text in all its languages. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TextTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private fun inLanguage(tag: String): Context = app.createConfigurationContext(Lang.only(tag)!!)
    private val others get() = Lang.available(app) - "en"

    private fun strings(folder: String) = Regex("""<string name="(\w+)">(.*?)</string>""").findAll(File("src/main/res/$folder/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    @Test fun nothingIsMissing() {
        val english = strings("values")
        fun places(s: String) = Regex("""%\d\$[.\d]*[a-z]""").findAll(s).map { it.value }.sorted().toList()
        for (f in listOf("values-es", "values-ru", "values-zh-rCN", "values-pt-rBR", "values-th", "values-in")) {
            val s = strings(f)
            assertEquals(f, english.keys, s.keys)
            for ((k, v) in s) assertEquals("$f $k", places(english[k]!!), places(v))
        }
        assertEquals(listOf("en", "es", "ru", "zh-CN", "pt-BR", "th", "id"), Lang.available(app))
        for (tag in Lang.available(app)) assertEquals(Locale.forLanguageTag(tag), Locale.forLanguageTag(inLanguage(tag).getString(R.string.this_language)))
    }

    /** Every message for the person, in Rust and in Kotlin, is one that Words knows: a changed word would show up in English. */
    @Test fun messagesAreKnown() {
        val rust = listOf("config", "model", "engine", "files").flatMap { File("../rust/src/$it.rs").readText().substringBefore("#[cfg(test)]").lines() }
            .filter { "bad(" in it || "=> format!(\"This is a voice" in it || Regex("""=> "[A-Z].* .*"\.into\(\)""").containsMatchIn(it) }
        val kotlin = listOf("Importer", "ImportSheet", "Player").flatMap { File("src/main/java/com/gil/byd/destroyer/voice/$it.kt").readText().lines() }.filter { "BadVoice(" in it || "Step.Failed(" in it || "problem_.value = e" in it }
        val said = (rust + kotlin).flatMap { l -> Regex(""""((?:[^"\\]|\\.)*)"""").findAll(l).map { it.groupValues[1] } }
            .map { it.replace("\\\"", "\"").replace(Regex("""\$?\{[^}]*\}|\$\w+"""), "x") }.filter { it.firstOrNull()?.isUpperCase() == true && it.trim().count { c -> c == ' ' } > 1 || it.startsWith("x.json") }
            .map { if (it.endsWith("brought in")) "$it: x" else it } + listOf("The voice couldn't be brought in.", "The voice's files can't be read: x", "It didn't work", "Another app", "Comes with the app", "Internal storage", "Speaker 2")
        assertTrue("$said", said.size > 25)
        for (s in said) {
            assertNotNull(s, Words.find(app, s))
            assertEquals(s, Words.of(inLanguage("en"), s))
            for (l in others) assertNotEquals("$l: $s", s, Words.of(inLanguage(l), s))
        }
        assertEquals("Недостаточно места: этому голосу нужно 63 МБ.", Words.of(inLanguage("ru"), "Not enough free space: this voice needs 63 MB."))
        assertNull(Words.find(app, "GLaDOS")); assertEquals("Download", Words.of(inLanguage("es"), "Download"))
    }

    @Test fun languagesAndSentences() {
        assertEquals("Alemán (Alemania)", Lang.ofVoice(inLanguage("es"), Locale.GERMANY)); assertEquals("German (Germany)", Lang.ofVoice(inLanguage("en"), Locale.GERMANY))
        assertEquals("Bahasa Indonesia", Lang.name("id"))
        for (tag in Lang.available(app)) {
            val l = VoiceConfig.parse(EngineTest.json(accent = if (tag == "zh-CN") "cmn" else tag.lowercase())).locale.language
            assertEquals(tag, 3, Samples.quick(l).size)
            if (tag != "en") assertNotEquals(tag, Samples.of("en"), Samples.of(l))
        }
        assertTrue(Samples.quick("de").isEmpty())
    }

    /** The picked language counts; dark, turned and text size still come from the device. */
    @Test fun screenInThePickedLanguage() {
        app.getSharedPreferences("voice", 0).edit().putBoolean("first_done", true).putBoolean("first_jarvis", true).commit()
        RuntimeEnvironment.setQualifiers("+land-night"); RuntimeEnvironment.setFontScale(1.3f)
        Lang.choose(app, "ru")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val c = a.resources.configuration
        assertEquals("Голоса", a.getString(R.string.tab_voices))
        assertEquals(1.3f, c.fontScale); assertEquals(Configuration.UI_MODE_NIGHT_YES, c.uiMode and Configuration.UI_MODE_NIGHT_MASK); assertEquals(Configuration.ORIENTATION_LANDSCAPE, c.orientation)
        Lang.choose(app, "")
        assertEquals("Voices", Robolectric.buildActivity(MainActivity::class.java).setup().get().getString(R.string.tab_voices))
    }
}
