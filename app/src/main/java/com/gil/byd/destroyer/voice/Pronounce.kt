package com.gil.byd.destroyer.voice

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/** espeak-ng's own files (how each language is pronounced), unpacked from the app once. The core reads them. */
object Pronounce {
    /** Goes up when espeak-ng-data.zip changes, so it's unpacked again. */
    private const val DATA = 1
    private var ready: String? = null

    @Synchronized
    fun data(ctx: Context): String {
        ready?.let { return it }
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
        return dir.path.also { ready = it }
    }
}
