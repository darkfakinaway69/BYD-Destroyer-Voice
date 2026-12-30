package com.gil.byd.destroyer.voice

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** A voice in the app: files/voices/<id>/ with voice.onnx, voice.json (its own settings) and about.json (name and speaker, ours). */
data class InstalledVoice(val id: String, val name: String, val locale: Locale, val speakers: List<String>, val speaker: Int, val bytes: Long, val folder: File) 

/** The voices in the app and the one in use. */
object Voices {
    private const val PREFS = "voice"
    private const val PICKED = "picked"
    /** [done]: remembers that it was copied out of the app. */
    class BuiltIn(val id: String, val name: String, val done: String) { val files get() = "voices/$id" }
    val BUILT_IN = listOf(BuiltIn("glados", "GLaDOS", "first_done"), BuiltIn("jarvis", "JARVIS", "first_jarvis"))
    private val all = MutableStateFlow<List<InstalledVoice>>(emptyList())
    private val now = MutableStateFlow<String?>(null)
    private var ready = false
    val list: StateFlow<List<InstalledVoice>> get() = all
    /** The id of the voice in use. */
    val picked: StateFlow<String?> get() = now

    fun root(ctx: Context) = File(ctx.filesDir, "voices").apply { mkdirs() }

    @Synchronized fun init(ctx: Context) {
        if (ready) return
        ready = true
        first(ctx, BUILT_IN[0]); reload(ctx)
        // The others don't hold up the start: 63 MB to copy.
        val app = ctx.applicationContext
        kotlin.concurrent.thread(name = "built-in") { for (b in BUILT_IN.drop(1)) if (first(app, b)) reload(app) }
    }

    /**
     * The voices that come with the app: GLaDOS (the owner's default, 2026-12-29) and JARVIS (owner, 2026-12-30). Each is copied out once; once
     * removed it stays away, and Import offers it again. An update brings a new one without changing the pick. @return whether it's new here.
     */
    private fun first(ctx: Context, b: BuiltIn): Boolean {
        val p = ctx.getSharedPreferences(PREFS, 0)
        if (p.getBoolean(b.done, false) || root(ctx).usableSpace < 120_000_000) return false
        val dir = File(root(ctx), ".first-${b.id}")
        try {
            dir.deleteRecursively(); dir.mkdirs()
            val json = ctx.assets.open("${b.files}/voice.json").use { it.readBytes() }.also { File(dir, "voice.json").writeBytes(it) }
            // The person imported this very voice before: no second one.
            val here = root(ctx).listFiles().orEmpty().any { d -> !d.name.startsWith(".") && File(d, "voice.json").let { it.exists() && it.readBytes().contentEquals(json) } }
            if (!here) {
                ctx.assets.open("${b.files}/voice.onnx").use { i -> File(dir, "voice.onnx").outputStream().use { i.copyTo(it, 1 shl 18) } }
                about(dir, b.name, 0)
            }
            if (here || dir.renameTo(File(root(ctx), b.id))) p.edit().putBoolean(b.done, true).apply()
            return !here
        } catch (_: Exception) { return false      // no room, or a build without its files
        } finally { dir.deleteRecursively() }
    }

    @Synchronized
    fun reload(ctx: Context) {
        all.value = root(ctx).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.mapNotNull(::read).sortedBy { it.name.lowercase() }
        val saved = ctx.getSharedPreferences(PREFS, 0).getString(PICKED, null)
        now.value = (all.value.firstOrNull { it.id == saved } ?: all.value.firstOrNull { it.id == BUILT_IN[0].id } ?: all.value.firstOrNull())?.id
    }

    private fun read(dir: File): InstalledVoice? = try {
        val about = JSONObject(File(dir, "about.json").readText())
        val c = VoiceConfig.parse(File(dir, "voice.json").readText())
        val model = File(dir, "voice.onnx")
        if (!model.exists()) null
        else InstalledVoice(dir.name, about.getString("name"), c.locale, c.speakers, about.optInt("speaker").coerceIn(0, c.speakers.size - 1), model.length(), dir)
    } catch (_: Exception) { null }

    fun current(): InstalledVoice? = all.value.firstOrNull { it.id == now.value }

    fun pick(ctx: Context, id: String) {
        ctx.getSharedPreferences(PREFS, 0).edit().putString(PICKED, id).apply()
        val before = now.value
        now.value = id
        if (before != null && before != id) kotlin.concurrent.thread { Speech.forget(before) }      // its memory
    }

    /** Changes the name or the speaker of a voice. */
    fun change(ctx: Context, v: InstalledVoice, name: String = v.name, speaker: Int = v.speaker) {
        about(v.folder, name, speaker)
        reload(ctx)
    }

    fun about(dir: File, name: String, speaker: Int) = File(dir, "about.json").writeText(JSONObject().put("name", name).put("speaker", speaker).toString())

    fun remove(ctx: Context, v: InstalledVoice) {
        Speech.forget(v.id)
        v.folder.deleteRecursively()
        reload(ctx)
    }

    /** The voice for a language: the one in use when it speaks it, else the first that does. [language]: two or three letters. */
    fun forLanguage(language: String): InstalledVoice? {
        fun speaks(v: InstalledVoice) = v.locale.language.equals(language, true) || iso3(v.locale).equals(language, true)
        return current()?.takeIf(::speaks) ?: all.value.firstOrNull(::speaks)
    }

    fun iso3(l: Locale): String = try { l.isO3Language } catch (_: Exception) { l.language }
    fun country3(l: Locale): String = try { l.isO3Country } catch (_: Exception) { "" }
}

/** How the voice speaks. The same for every voice and every app. */
data class Style(val speed: Float = 1f, val pitch: Float = 1f, val mood: Mood = Mood.NATURAL, val even: Boolean = true) {
    /** How much the voice varies its tone and timing; [share] of what the voice's maker chose. */
    enum class Mood(val label: String, val share: Float, val text: Int, val note: Int) {
        STEADY("Steady", 0.35f, R.string.mood_steady, R.string.mood_steady_note), NATURAL("Natural", 1f, R.string.mood_natural, R.string.mood_natural_note), LIVELY("Lively", 1.3f, R.string.mood_lively, R.string.mood_lively_note)
    }

    companion object {
        private val flow = MutableStateFlow(Style())
        private var ready = false
        val state: StateFlow<Style> get() = flow

        @Synchronized fun init(ctx: Context) {
            if (ready) return
            ready = true
            val p = ctx.getSharedPreferences("voice", 0)
            flow.value = Style(p.getFloat("speed", 1f), p.getFloat("pitch", 1f), Mood.entries.firstOrNull { it.name == p.getString("mood", null) } ?: Mood.NATURAL, p.getBoolean("even", true))
        }

        fun set(ctx: Context, s: Style) {
            flow.value = s
            ctx.getSharedPreferences("voice", 0).edit().putFloat("speed", s.speed).putFloat("pitch", s.pitch).putString("mood", s.mood.name).putBoolean("even", s.even).apply()
        }
    }
}
