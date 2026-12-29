package com.gil.byd.destroyer.voice

import android.content.Context
import com.github.csukuangfj.piper.phonemize.PiperPhonemize
import java.io.File
import java.text.Normalizer
import java.util.zip.ZipInputStream

/** Text → the sounds a voice is trained on, sentence by sentence (espeak-ng). One text at a time: the library isn't made for more. */
object Pronounce {
    /** Goes up when espeak-ng-data.zip changes, so it's unpacked again. */
    private const val DATA = 1
    /** A sentence longer than this is cut at a comma or a space: the model's memory use grows with it. */
    const val LONGEST = 320
    private var ready = false

    @Synchronized
    private fun prepare(ctx: Context) {
        if (ready) return
        val dir = File(ctx.noBackupFilesDir, "espeak-$DATA")
        val done = File(dir, "done")
        if (!done.exists()) {
            dir.deleteRecursively(); dir.mkdirs()
            ZipInputStream(ctx.assets.open("espeak-ng-data.zip").buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val f = File(dir, e.name)
                    if (!f.canonicalPath.startsWith(dir.canonicalPath) || e.isDirectory) continue
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zip.copyTo(it) }
                }
            }
            done.createNewFile()
        }
        check(PiperPhonemize.nativeInitialize(dir.path) >= 0) { "espeak-ng didn't start" }
        ready = true
    }

    @Synchronized
    fun sentences(ctx: Context, text: String, voice: VoiceConfig): List<IntArray> {
        val clean = tidy(text)
        if (clean.none { it.isLetterOrDigit() }) return emptyList()
        if (voice.letters) return cut(Normalizer.normalize(clean.lowercase(voice.locale), Normalizer.Form.NFD).codePoints().toArray())
        prepare(ctx)
        val handle = PiperPhonemize.nativeText(clean, voice.accent)
        if (handle == 0L) return emptyList()
        try {
            return (0 until PiperPhonemize.nativeGetNumSentences(handle)).flatMap { cut(PiperPhonemize.nativeGetPhonemes(handle, it)) }.filter { it.isNotEmpty() }
        } finally { PiperPhonemize.nativeDestroyResult(handle) }
    }

    /** What an app may put in a text that isn't meant to be said, and an end to the sentence: without one the voice stops in mid-air. */
    fun tidy(text: String): String {
        val t = text.replace(Regex("<[^<>]{1,200}>"), " ").replace(Regex("[*_#`~|]+"), " ").replace(Regex("\\s+"), " ").trim()
        return if (t.isEmpty() || t.last() in ".!?…。！？:;,") t else "$t."
    }

    internal fun cut(sounds: IntArray): List<IntArray> {
        if (sounds.size <= LONGEST) return listOf(sounds)
        val out = ArrayList<IntArray>()
        var from = 0
        while (sounds.size - from > LONGEST) {
            val end = from + LONGEST
            val at = (end - 1 downTo from + LONGEST / 3).firstOrNull { sounds[it] == ','.code || sounds[it] == ';'.code || sounds[it] == ':'.code }
                ?: (end - 1 downTo from + LONGEST / 3).firstOrNull { sounds[it] == ' '.code } ?: (end - 1)
            out += sounds.copyOfRange(from, at + 1)
            from = at + 1
        }
        if (from < sounds.size) out += sounds.copyOfRange(from, sounds.size)
        return out
    }
}
