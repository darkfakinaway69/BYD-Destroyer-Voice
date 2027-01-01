package com.gil.byd.destroyer.voice

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Preview pictures of the screens (the car's 1920×1080, 240 dpi head unit, and a phone). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class ShotsTest {
    private val out = File(System.getProperty("shot.dir") ?: "screenshots").apply { mkdirs() }
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun voices(vararg v: Triple<String, String, Int>) {
        app.getSharedPreferences("voice", 0).edit().putBoolean("first_done", true).putBoolean("first_jarvis", true).commit()      // without the real GLaDOS
        Voices.root(app).deleteRecursively()
        v.forEachIndexed { i, (name, accent, mb) ->
            val d = File(Voices.root(app), "v$i").apply { mkdirs() }
            File(d, "voice.json").writeText(EngineTest.json(if (name == "Libri") """"num_speakers":3,""" else "", accent)); Voices.about(d, name, 0)
            java.io.RandomAccessFile(File(d, "voice.onnx"), "rw").use { it.setLength(mb * 1_000_000L) }
        }
        Voices.reload(app)
        Voices.list.value.firstOrNull { it.name == "GLaDOS" }?.let { Voices.pick(app, it.id) }
    }

    private fun draw(name: String, a: ComponentActivity) {
        repeat(12) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(20) }
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(out, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(name: String, section: Shown, night: Boolean, some: Boolean = true) {
        RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
        if (some) voices(Triple("GLaDOS", "en-us", 64), Triple("Libri", "en-us", 77), Triple("Thorsten", "de", 63)) else voices()
        startSection = section
        draw(name, Robolectric.buildActivity(MainActivity::class.java).setup().get())
    }

    @Test fun voices() { shot("voices-light", Shown.VOICES, false); shot("voices-dark", Shown.VOICES, true) }
    @Test fun empty() = shot("empty", Shown.VOICES, true, some = false)
    @Test fun sound() { shot("sound-light", Shown.SOUND, false); shot("sound-dark", Shown.SOUND, true) }
    @Test fun appSection() {
        Speech.note(Speech.Said("Maps", "In 300 meters, turn right.", 180, 2.4f)); Speech.note(Speech.Said("BYD Destroyer Assistant", "It's 24 degrees and sunny in London.", 260, 3.1f)); Speech.note(Speech.Said("BYD Destroyer Assistant", "Here is a long answer that was stopped.", 260, 1.2f, cut = true))
        shot("app-light", Shown.APP, false); shot("app-dark", Shown.APP, true)
    }
    /** A version that is ready, with what's new in it. */
    @Test fun updateReady() {
        File(app.cacheDir, "update.apk").writeText("x")
        app.getSharedPreferences("update", 0).edit().putString("ready", "99.0.0").putString("notes", "99.0.0\n• Something new\n• And one more thing").commit()
        shot("app-update", Shown.APP, false)
    }
    @Test fun phone() { RuntimeEnvironment.setQualifiers("w411dp-h914dp-port-xhdpi"); shot("phone-voices", Shown.VOICES, false); shot("phone-sound", Shown.SOUND, false); shot("phone-app", Shown.APP, true) }

    /** The longest words have to fit too, on the car's screen and on a phone. */
    @Test fun inOtherLanguages() {
        Speech.note(Speech.Said("Maps", "In 300 meters, turn right.", 180, 2.4f)); Speech.note(Speech.Said("Another app", "Stopped.", 260, 1.2f, cut = true))
        for (l in listOf("es", "ru", "zh-CN", "pt-BR", "th", "id")) {
            Lang.choose(app, l)
            RuntimeEnvironment.setQualifiers("w1280dp-h720dp-land-hdpi")
            for (s in Shown.entries) shot("$l-${s.name.lowercase()}", s, false)
            RuntimeEnvironment.setQualifiers("w411dp-h914dp-port-xhdpi")
            for (s in Shown.entries) shot("$l-phone-${s.name.lowercase()}", s, false)
        }
        Lang.choose(app, "")
    }

    /** Not Step.Looking and Step.Working: their loading shapes never rest, and the test would wait for it forever. */
    @Test fun importing() {
        fun s(n: String, mb: Int) = Importer.Source(n, mb * 1_000_000L) { ByteArray(0).inputStream() }
        val found = listOf(Importer.Found(s("glados_piper_medium.onnx", 64), s("j", 1), "Download"), Importer.Found(s("en_US-amy-medium.onnx", 63), null, "Download"))
        for ((name, step) in listOf("ask" to Step.Ask, "pick" to Step.Pick(found), "none" to Step.Pick(emptyList()), "guide" to Step.Guide, "failed" to Step.Failed("This .onnx file isn't a Piper voice."))) {
            RuntimeEnvironment.setQualifiers("w640dp-h360dp-land-hdpi")
            val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            a.setContent { VoiceTheme { Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) { Box(Modifier.padding(top = 24.dp)) { ImportContent(step, 0.45f, {}, {}, {}, {}, {}, {}) } } } }
            draw("import-$name", a)
        }
    }
}
