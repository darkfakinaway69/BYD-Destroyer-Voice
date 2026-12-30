package com.gil.byd.destroyer.voice

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * What the voice did, for finding faults (owner, 2026-12-30): kept in a small file, shown in App › Log with Close, Save to Downloads
 * and Share below it, as in BYD Destroyer Services. Never holds the words that were said, only how many letters.
 */
object VoiceLog {
    private const val MAX = 2000
    private val lines = ArrayDeque<String>()
    private val io = Executors.newSingleThreadExecutor()
    private var file: File? = null

    @Synchronized fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.filesDir, "log.txt").also { file = it }
        io.execute { try { if (f.exists()) synchronized(lines) { lines.addAll(0, f.readLines().takeLast(MAX)) } } catch (_: Exception) {} }
        add("App started")
    }

    fun add(what: String) {
        val line = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date()) + " " + what
        Log.i("Voice", what)
        synchronized(lines) { lines.addLast(line); while (lines.size > MAX) lines.removeFirst() }
        val f = file ?: return
        // Added at the end; written anew only when it has grown to twice its size.
        io.execute { try { if (f.length() > 400_000) f.writeText(synchronized(lines) { lines.joinToString("\n", postfix = "\n") }) else f.appendText(line + "\n") } catch (_: Exception) {} }
    }

    class Report(val name: String, val text: String)

    /** Off the main thread. */
    fun report(ctx: Context): Report {
        val now = Date()
        val style = Style.state.value
        val text = buildString {
            appendLine("BYD Destroyer Voice log")
            appendLine("Saved: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)}")
            appendLine("App: ${try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "?" }}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${Build.DISPLAY}")
            appendLine("Voice: ${Voices.current()?.let { "${it.name} (${it.locale.toLanguageTag()})" } ?: "none"}, ${Voices.list.value.size} installed · the head unit's voice: ${isDefault(ctx)}")
            appendLine("Sound: speed ${style.speed}, pitch ${style.pitch}, ${style.mood.label}, even volume ${style.even}, preview on ${PreviewVolume.state.value.label}, app language ${Lang.chosen(ctx).ifEmpty { "device" }}")
            appendLine("\n==== What the voice did (without the words) ====")
            appendLine(synchronized(lines) { lines.joinToString("\n") })
            appendLine("\n==== Android log (this app) ====")
            append(try {
                val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "2000").redirectErrorStream(true).start()
                p.inputStream.bufferedReader().readLines().also { p.waitFor() }.filterNot { " Voice   : " in it }.joinToString("\n")
            } catch (e: Exception) { "couldn't be read: ${e.message}" })
        }
        return Report("BYD-Destroyer-Voice-log-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now) + ".txt", text)
    }

    /** To Downloads, read back to be sure. The place, or null. Off the main thread. */
    fun save(ctx: Context, r: Report): String? = try {
        val bytes = r.text.toByteArray()
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, r.name); put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        })!!
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        if (ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().size } == bytes.size) "Download/${r.name}" else null
    } catch (e: Exception) { add("The log couldn't be saved: $e"); null }

    /** The file itself for another app. Off the main thread. */
    fun shareIntent(ctx: Context, r: Report): Intent {
        val f = File(File(ctx.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }, r.name).apply { writeText(r.text) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        return Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "BYD Destroyer Voice log")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(r.name, uri) }
    }
}
