package com.gil.byd.destroyer.voice

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.util.Locale

/** Finds Piper voices on the head unit and brings them into the app. */
object Importer {
    class Source(val name: String, val bytes: Long, val open: () -> InputStream)
    /** A voice file found, with its settings file ([settings] null: it isn't next to it). */
    class Found(val model: Source, val settings: Source?, val where: String) {
        val name get() = nice(model.name)
    }

    /** Voices in Download and other folders, and on USB sticks: every .onnx with (or missing) its .onnx.json. */
    fun find(ctx: Context): List<Found> {
        val roots = LinkedHashSet<File>()
        @Suppress("DEPRECATION") roots += Environment.getExternalStorageDirectory()
        ctx.getExternalFilesDirs(null).filterNotNull().forEach { f -> roots += File(f.path.substringBefore("/Android/")) }
        File("/storage").listFiles().orEmpty().filter { it.name != "emulated" && it.name != "self" && it.canRead() }.forEach { roots += it }
        return roots.map { it.canonicalFile }.distinct().flatMap { find(it) } + builtIn(ctx)
    }

    /** GLaDOS from the app itself, when she was removed. */
    fun builtIn(ctx: Context): List<Found> = try {
        if (Voices.list.value.any { it.id == "glados" }) emptyList()
        else ctx.assets.openFd("${Voices.BUILT_IN}/voice.onnx").use { fd ->
            listOf(Found(Source("glados.onnx", fd.length) { ctx.assets.open("${Voices.BUILT_IN}/voice.onnx") }, Source("glados.onnx.json", 0) { ctx.assets.open("${Voices.BUILT_IN}/voice.json") }, "Comes with the app"))
        }
    } catch (_: Exception) { emptyList() }

    fun find(root: File): List<Found> = root.walkTopDown().maxDepth(5)
        .onEnter { it == root || (!it.name.startsWith(".") && !(it.name == "Android" && it.parentFile == root)) }
        .filter { it.isFile && it.extension.equals("onnx", true) && it.length() > 1_000_000 }.take(60)
        .map { f -> Found(source(f), settingsOf(f)?.let(::source), f.parentFile?.takeIf { it != root }?.name ?: "Internal storage") }.toList()

    private fun source(f: File) = Source(f.name, f.length()) { f.inputStream() }

    private fun settingsOf(model: File): File? {
        val near = model.parentFile?.listFiles().orEmpty().filter { it.name.endsWith(".json", true) && it.length() in 200..2_000_000 }
        return near.firstOrNull { it.name.equals(model.name + ".json", true) } ?: near.firstOrNull { it.nameWithoutExtension.equals(model.nameWithoutExtension, true) }
            ?: near.singleOrNull()?.takeIf { "phoneme_id_map" in it.readText() }
    }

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
        if (model == null) throw BadVoice(if (settings != null) "Pick the big .onnx file too: this is only its settings file." else wrong(all.firstOrNull()?.name.orEmpty()))
        return Found(model, settings, "")
    }

    private fun wrong(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "pth", "pt", "ckpt", "safetensors" -> "This is a voice for making voices on a computer (.${name.substringAfterLast('.')}). Look for a Piper version: an .onnx file."
        "nemo", "riva" -> "NVIDIA voices don't work here. Look for a Piper version: an .onnx file."
        "zip", "gz", "bz2", "7z", "rar" -> "Unpack this file first, then pick the .onnx file and the .onnx.json file inside."
        else -> "Pick a Piper voice: the .onnx file and its .onnx.json file."
    }

    /** "glados_piper_medium.onnx" → "Glados"; "en_US-amy-medium.onnx" → "Amy". The person can change it. */
    fun nice(file: String): String {
        val words = file.removeSuffix(".onnx").removeSuffix(".ONNX").replace(Regex("^[a-z]{2,3}[_-][A-Z]{2}[-_]"), "").split('_', '-', ' ', '.')
        val skip = setOf("piper", "medium", "low", "high", "vits", "model", "voice", "x", "onnx", "en", "us")
        val kept = words.filter { it.isNotBlank() && it.lowercase(Locale.ROOT) !in skip }
        return when (val n = kept.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase(Locale.ROOT) } }) { "" -> "My voice"; "Glados" -> "GLaDOS"; else -> n }
    }

    /** A name no other voice has: "GLaDOS", then "GLaDOS High" (the file's quality), then "GLaDOS 2". */
    fun free(name: String, file: String, taken: List<String>): String {
        fun ok(n: String) = taken.none { it.equals(n, true) }
        if (ok(name)) return name
        val quality = Regex("(?i)(?<![a-z])(x_low|low|medium|high)(?![a-z])").find(file)?.value?.lowercase()?.replace('_', '-')?.replaceFirstChar { it.uppercase() }
        return listOfNotNull(quality?.let { "$name $it" }).firstOrNull(::ok) ?: (2..99).map { "$name $it" }.first(::ok)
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
            val heard = PiperModel(File(dir, "voice.onnx"), config).use { m ->
                val s = Pronounce.sentences(ctx, Samples.of(config.locale.language), config).firstOrNull() ?: throw BadVoice("This voice's language (\"${config.accent}\") isn't known to the app.")
                m.make(config.numbers(s), 0, config.noise, config.length, config.noiseW, Stopper())
            }
            if (heard == null || heard.size < config.sampleRate / 5 || Sound.loudness(heard, config.sampleRate) < 0.002f) throw BadVoice("The voice opened but stayed silent.")
            progress(1f)
            Voices.about(dir, free(name.trim().ifEmpty { f.name }, f.model.name, Voices.list.value.map { it.name }), 0)
            val id = if (f.where == "Comes with the app") "glados" else "v" + System.currentTimeMillis().toString(36)
            if (!dir.renameTo(File(root, id))) throw BadVoice("The voice couldn't be saved.")
            Voices.reload(ctx)
            Voices.pick(ctx, id)
            return Voices.list.value.first { it.id == id }
        } catch (e: BadVoice) { throw e } catch (e: Exception) {
            throw BadVoice("The voice couldn't be brought in" + (e.message?.let { ": $it" } ?: "."))
        } finally { dir.deleteRecursively() }
    }
}
