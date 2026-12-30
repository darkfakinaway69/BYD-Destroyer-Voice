package com.gil.byd.destroyer.voice

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream

/** Finds Piper voices on the head unit and brings them into the app. */
object Importer {
    class Source(val name: String, val bytes: Long, val open: () -> InputStream)
    /** A voice file found, with its settings file ([settings] null: it isn't next to it). */
    class Found(val model: Source, val settings: Source?, val where: String) {
        val name get() = Core.nice(model.name)
    }

    /** Voices in Download and other folders, and on USB sticks: every .onnx with (or missing) its .onnx.json. */
    fun find(ctx: Context): List<Found> {
        val roots = LinkedHashSet<File>()
        @Suppress("DEPRECATION") roots += Environment.getExternalStorageDirectory()
        ctx.getExternalFilesDirs(null).filterNotNull().forEach { f -> roots += File(f.path.substringBefore("/Android/")) }
        File("/storage").listFiles().orEmpty().filter { it.name != "emulated" && it.name != "self" && it.canRead() }.forEach { roots += it }
        return roots.map { it.canonicalFile }.distinct().flatMap { find(it) } + builtIn(ctx)
    }

    /** The app's own voices that were removed. */
    fun builtIn(ctx: Context): List<Found> = Voices.BUILT_IN.filter { b -> Voices.list.value.none { it.id == b.id } }.mapNotNull { b ->
        try {
            ctx.assets.openFd("${b.files}/voice.onnx").use { fd ->
                Found(Source("${b.id}.onnx", fd.length) { ctx.assets.open("${b.files}/voice.onnx") }, Source("${b.id}.onnx.json", 0) { ctx.assets.open("${b.files}/voice.json") }, "Comes with the app")
            }
        } catch (_: Exception) { null }
    }

    fun find(root: File): List<Found> = Core.find(root.path).toList().chunked(3).map { (model, settings, where) ->
        Found(source(File(model)), settings.ifEmpty { null }?.let { source(File(it)) }, where)
    }

    private fun source(f: File) = Source(f.name, f.length()) { f.inputStream() }

    /** The files picked in Android's own file picker. */
    fun picked(ctx: Context, uris: List<Uri>): Found {
        val all = uris.map { u ->
            var name = u.lastPathSegment.orEmpty(); var size = -1L
            ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0) ?: name; if (!c.isNull(1)) size = c.getLong(1) }
            }
            Source(name, size) { ctx.contentResolver.openInputStream(u) ?: throw BadVoice("The file can't be opened.") }
        }
        val model = all.firstOrNull { it.name.endsWith(".onnx", true) }
        val settings = all.firstOrNull { it.name.contains(".json", true) }
        if (model == null) throw BadVoice(if (settings != null) "Pick the big .onnx file too: this is only its settings file." else Core.wrong(all.firstOrNull()?.name.orEmpty()))
        return Found(model, settings, "")
    }

    /** Copies a voice in and tries it before it counts. [progress] 0..1. Throws [BadVoice] with words for the person. */
    fun bringIn(ctx: Context, f: Found, name: String, progress: (Float) -> Unit): InstalledVoice {
        val settings = f.settings ?: throw BadVoice("${f.model.name}.json is missing. It's a small file next to the voice on the website: download it into the same folder.")
        val root = Voices.root(ctx)
        val space = f.model.bytes
        if (space > 0 && root.usableSpace < space + 50_000_000) throw BadVoice("Not enough free space: this voice needs ${space / 1_000_000} MB.")
        val dir = File(root, ".new").apply { deleteRecursively(); mkdirs() }
        try {
            val text = settings.open().use { it.readBytes() }.also { if (it.size > 5_000_000) throw BadVoice("The settings file is too big to be one.") }.toString(Charsets.UTF_8)
            val config = VoiceConfig.parse(text)
            // The same voice again: no second copy, just use it.
            Voices.list.value.firstOrNull { it.bytes == space && File(it.folder, "voice.json").readText() == text }?.let { Voices.pick(ctx, it.id); return Voices.current()!! }
            File(dir, "voice.json").writeText(text)
            f.model.open().use { input ->
                File(dir, "voice.onnx").outputStream().use { output ->
                    val b = ByteArray(1 shl 18); var done = 0L
                    while (true) {
                        val n = input.read(b); if (n < 0) break
                        output.write(b, 0, n); done += n
                        if (space > 0) progress((done.toFloat() / space).coerceAtMost(1f) * 0.8f)
                    }
                }
            }
            progress(0.85f)
            Core.tryOut(dir.path, Samples.of(config.locale.language), Pronounce.data(ctx))
            progress(1f)
            Voices.about(dir, Core.free(name.trim().ifEmpty { f.name }, f.model.name, Voices.list.value.map { it.name }.toTypedArray()), 0)
            val id = if (f.where == "Comes with the app") f.model.name.removeSuffix(".onnx") else "v" + System.currentTimeMillis().toString(36)
            if (!dir.renameTo(File(root, id))) throw BadVoice("The voice couldn't be saved.")
            Voices.reload(ctx)
            Voices.pick(ctx, id)
            return Voices.list.value.first { it.id == id }
        } catch (e: BadVoice) { throw e } catch (e: Exception) {
            throw BadVoice("The voice couldn't be brought in" + (e.message?.let { ": $it" } ?: "."))
        } finally { dir.deleteRecursively() }
    }
}
