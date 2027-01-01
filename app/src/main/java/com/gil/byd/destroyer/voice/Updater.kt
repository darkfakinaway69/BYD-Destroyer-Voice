package com.gil.byd.destroyer.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread

/**
 * Updates from the public releases (owner, 2027-01-01), taken from BYD Destroyer Services' Updater.kt: keep them alike. Looks at most
 * once a day, downloads a newer APK in the background and says so in a notification. Android asks the person to confirm the install;
 * nothing installs silently. Regular versions only, or test versions too (App › Updates). The only thing this app uses the internet for.
 */
object Updater {
    private const val RELEASES = "https://api.github.com/repos/darkfakinaway69/BYD-Destroyer-Voice/releases?per_page=20"
    const val RELEASES_PAGE = "https://github.com/darkfakinaway69/BYD-Destroyer-Voice/releases"
    @Volatile var signatureMismatch = false
    private const val DAY_MS = 20 * 60 * 60 * 1000L
    /** After a check that got no answer (the car starts before it is online), the next one may come this soon. */
    private const val RETRY_MS = 15 * 60 * 1000L
    const val ACTION_INSTALLED = "com.gil.byd.destroyer.voice.action.UPDATE_RESULT"

    class Release(val version: String, val apk: String, val test: Boolean, val notes: String = "")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)

    fun testVersions(ctx: Context) = prefs(ctx).getBoolean("test", false)
    fun setTestVersions(ctx: Context, on: Boolean) {
        val before = ready(ctx)
        prefs(ctx).edit().putBoolean("test", on).putLong("checked", 0).apply()
        if (before != null && ready(ctx) == null) ctx.getSystemService(NotificationManager::class.java)?.cancel(READY)
    }
    /** A test version that was downloaded is no longer offered once test versions are switched off. */
    private fun wanted(ctx: Context, version: String) = testVersions(ctx) || ".dev-" !in version

    fun current(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    private fun currentCode(ctx: Context): Long = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    /** The version downloaded and ready to install, or null. */
    fun ready(ctx: Context): String? {
        val v = prefs(ctx).getString("ready", null) ?: return null
        return v.takeIf { wanted(ctx, it) && apk(ctx).exists() && newer(it, current(ctx)) }
    }

    /** What's new in the version that is ready, from its release notes. */
    fun notes(ctx: Context): String = prefs(ctx).getString("notes", "") ?: ""

    private fun apk(ctx: Context) = File(ctx.cacheDir, "update.apk")

    /**
     * Deletes the downloaded update once it's installed (owner, 2026-12-18: nothing left behind), and a download that was
     * cut off. A version that is downloaded but not installed yet stays. Not while a check is running: it may be downloading.
     */
    fun cleanUp(ctx: Context, current: String = Updater.current(ctx)) {
        if (!checking.tryLock()) return
        try {
            val ready = prefs(ctx).getString("ready", null)
            if (ready != null && wanted(ctx, ready) && newer(ready, current)) return
            apk(ctx).delete()
            File(apk(ctx).path + ".part").delete()
            if (ready != null) prefs(ctx).edit().remove("ready").remove("notes").apply()
        } finally { checking.unlock() }
    }

    /** At most once a day, off the main thread; first deletes an update that's installed. */
    fun checkSometimes(ctx: Context) {
        val app = ctx.applicationContext
        runCatching { cleanUp(app) }
        if (Build.FINGERPRINT == "robolectric") return      // tests and preview pictures
        // (Checked "in the future": the car's clock was wrong then, so that doesn't count.)
        if (System.currentTimeMillis() - prefs(app).getLong("checked", 0) in 0 until DAY_MS) return
        prefs(app).edit().putLong("checked", System.currentTimeMillis()).apply()
        thread(name = "update") { runCatching { check(app, notify = true) } }
    }

    /** One check at a time: the daily one and Check now would otherwise download into the same file together. */
    internal val checking = ReentrantLock()

    /** Looks for a newer version and downloads it. Blocks: not on the main thread. Returns what to show the person. */
    fun check(ctx: Context, notify: Boolean = false, progress: (String) -> Unit = {}): String {
        if (!checking.tryLock()) {
            progress(words(ctx, R.string.u_waiting))
            checking.lock()
        }
        try { return checkNow(ctx, notify, progress).also { VoiceLog.add("Update: $it") } } finally { checking.unlock() }
    }

    private fun checkNow(ctx: Context, notify: Boolean, progress: (String) -> Unit): String {
        prefs(ctx).edit().putLong("checked", System.currentTimeMillis()).apply()
        val json = try { get(RELEASES) } catch (e: Busy) { soonAgain(ctx); return words(ctx, R.string.u_github_busy) }
            catch (e: Exception) { soonAgain(ctx); return words(ctx, R.string.u_offline) }
        val found = pick(json, testVersions(ctx)) ?: return words(ctx, R.string.u_none_found)
        val name = found.version
        if (!newer(found.version, current(ctx))) return if (testVersions(ctx)) words(ctx, R.string.u_newest) else words(ctx, R.string.u_newest_regular)
        if (ready(ctx) == found.version) {
            prefs(ctx).edit().putString("notes", whatsNew(json, testVersions(ctx), current(ctx))).apply()
            return words(ctx, R.string.u_ready, name)
        }
        val file = apk(ctx)
        File(file.path + ".part").delete()
        // Says it's downloading, with how far (owner, 2026-12-18: a long "Checking…" looked like a bad connection).
        progress(words(ctx, R.string.u_downloading, name))
        try {
            download(found.apk, file) { done, total ->
                progress(if (total > 0) words(ctx, R.string.u_downloading_pct, name, (done * 100 / total).toInt(), mb(done), mb(total))
                    else words(ctx, R.string.u_downloading_mb, name, mb(done)))
            }
        } catch (e: Exception) { return words(ctx, R.string.u_download_failed, name) }
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, 0)
        if (info == null || info.packageName != ctx.packageName || info.longVersionCode <= currentCode(ctx)) {
            file.delete(); return words(ctx, R.string.u_bad_download, name)
        }
        prefs(ctx).edit().putString("ready", found.version).putString("notes", whatsNew(json, testVersions(ctx), current(ctx))).apply()
        if (notify) notifyReady(ctx, name)
        return words(ctx, R.string.u_ready, name)
    }

    /**
     * GitHub didn't answer: this check doesn't count as today's ([checkSometimes] may try again after [RETRY_MS]). A
     * download that was cut off does count, so a bad connection doesn't use up mobile data over and over.
     */
    internal fun soonAgain(ctx: Context) =
        prefs(ctx).edit().putLong("checked", System.currentTimeMillis() - DAY_MS + RETRY_MS).apply()

    /** The newest release the person wants, from GitHub's list (newest first). */
    fun pick(json: String, test: Boolean): Release? = releases(json, test).maxWithOrNull { a, b -> compare(a.version, b.version) }

    /**
     * What's new (owner, 2026-12-18: the update shows the changelogs): every release newer than [current] that the person
     * would get, newest first, each under its version.
     */
    fun whatsNew(json: String, test: Boolean, current: String): String =
        releases(json, test).filter { newer(it.version, current) }.sortedWith { a, b -> compare(b.version, a.version) }
            .joinToString("\n\n") { "${it.version}\n${it.notes}".trim() }

    /** A release's notes as plain text, without the install line and the markdown signs. */
    fun clean(body: String): String = body.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "").lines()
        .filterNot { it.startsWith("Install:") }
        .joinToString("\n") { it.replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1").replace("**", "").replace("`", "").replace(Regex("^- "), "• ").trimEnd() }
        .replace(Regex("\n{3,}"), "\n\n").trim()

    private fun releases(json: String, test: Boolean): List<Release> {
        val list = JSONArray(json)
        return (0 until list.length()).map { list.getJSONObject(it) }
            .filter { !it.optBoolean("draft") && (test || !it.optBoolean("prerelease")) }
            .mapNotNull { r ->
                val assets = r.optJSONArray("assets") ?: return@mapNotNull null
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") }
                    ?: return@mapNotNull null
                Release(r.optString("tag_name").removePrefix("v"), apk.optString("browser_download_url"), r.optBoolean("prerelease"), clean(r.optString("body")))
            }
    }

    /** "1.3.2" > "1.3.0.dev-2" > "1.3.0.dev-1"; a regular version comes after its own test versions. */
    fun compare(a: String, b: String): Int {
        fun parts(v: String): Pair<List<Int>, Int> {
            val dev = Regex("""\.dev-(\d+)$""").find(v)
            val base = v.removeSuffix(dev?.value ?: "").split('.').map { it.toIntOrNull() ?: 0 }
            return base to (dev?.groupValues?.get(1)?.toInt() ?: Int.MAX_VALUE)
        }
        val (x, dx) = parts(a); val (y, dy) = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return dx.compareTo(dy)
    }

    fun newer(a: String, b: String) = compare(a, b) > 0

    /**
     * Starts installing the downloaded version. Android shows its own confirmation. Null = started, else what to tell.
     * Blocks while it copies the download to Android's installer: not on the main thread.
     */
    fun install(ctx: Context): String? {
        if (ready(ctx) == null) return words(ctx, R.string.u_nothing)
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return words(ctx, R.string.u_allow)
        }
        return try {
            val installer = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName) }
            val id = installer.createSession(params)
            // The screen can be opened by any app: this secret shows that the answer really comes from Android (see [result]).
            val ticket = java.util.UUID.randomUUID().toString()
            prefs(ctx).edit().putString("ticket", ticket).commit()
            installer.openSession(id).use { session ->
                apk(ctx).inputStream().use { input -> session.openWrite("update.apk", 0, -1).use { input.copyTo(it); session.fsync(it) } }
                val back = Intent(ctx, MainActivity::class.java).setAction(ACTION_INSTALLED).putExtra(EXTRA_TICKET, ticket)
                session.commit(PendingIntent.getActivity(ctx, 7, back, PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
            }
            null
        } catch (e: Exception) {
            words(ctx, R.string.u_install_failed, e.message ?: "?")
        }
    }

    private const val EXTRA_TICKET = "ticket"

    /** Is this Android's answer to our own [install]? Another app could send the same intent, with a screen of its choice to open. */
    internal fun genuine(ctx: Context, intent: Intent): Boolean {
        val ticket = prefs(ctx).getString("ticket", null) ?: return false
        return intent.getStringExtra(EXTRA_TICKET) == ticket
    }

    /** Android's answer to [install], sent to the screen: its confirmation to show, or what went wrong. */
    fun result(ctx: Context, intent: Intent): String? = if (!genuine(ctx, intent)) {
        VoiceLog.add("Update: an install answer that isn't from our install was ignored"); null
    } else when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 1)) {
        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
            @Suppress("DEPRECATION") val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            ask?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; null
        }
        PackageInstaller.STATUS_SUCCESS -> { signatureMismatch = false; null }
        else -> {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 1)
            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
            if (status == PackageInstaller.STATUS_FAILURE_CONFLICT ||
                msg.contains("UPDATE_INCOMPATIBLE", ignoreCase = true) ||
                msg.contains("signatures do not match", ignoreCase = true)
            ) {
                signatureMismatch = true
                words(ctx, R.string.u_sig_mismatch)
            } else {
                words(ctx, R.string.u_not_installed, msg.ifEmpty { words(ctx, R.string.u_cancelled) })
            }
        }
    }

    private const val READY = 2      // 1 is KeepReady's
    private fun notifyReady(ctx: Context, version: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("updates", words(ctx, R.string.u_title), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 8, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(READY, Notification.Builder(ctx, "updates").setSmallIcon(R.drawable.ic_ready)
            .setContentTitle(words(ctx, R.string.u_notif_title, version))
            .setContentText(words(ctx, R.string.u_notif_text))
            .setStyle(Notification.BigTextStyle().bigText(notes(ctx).ifEmpty { words(ctx, R.string.u_notif_text) }))
            .setContentIntent(open).setAutoCancel(true).build())
    }

    private fun connect(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
        setRequestProperty("User-Agent", "BYD-Destroyer-Voice")
    }

    /** GitHub said no for now (its limit for apps without a sign-in: 60 requests an hour). */
    private class Busy : Exception()

    private fun get(url: String): String = connect(url).run {
        try {
            if (responseCode == 403 || responseCode == 429) throw Busy()
            inputStream.use { it.readBytes().decodeToString() }
        } finally { disconnect() }
    }

    /** In the language picked in the app, also from the background. */
    private fun words(ctx: Context, id: Int, vararg a: Any?): String = Lang.words(ctx).getString(id, *a)

    private fun mb(bytes: Long) = String.format(java.util.Locale.US, "%.1f", bytes / 1_048_576.0)

    /** [step]: bytes so far and in all (0 if unknown), about twice a second. */
    private fun download(url: String, to: File, step: (Long, Long) -> Unit) {
        val part = File(to.path + ".part")
        val c = connect(url)
        val total = c.contentLengthLong.coerceAtLeast(0)
        try { c.inputStream.use { input ->
            part.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                var told = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - told > 500) { told = now; step(done, total) }
                }
                step(done, total)
                // A download cut off part way isn't an update (its size is known in advance).
                if (total > 0 && done != total) throw java.io.IOException("cut off at $done of $total bytes")
            }
        } } finally { c.disconnect() }
        if (!part.renameTo(to)) { to.delete(); check(part.renameTo(to)) }
    }
}
