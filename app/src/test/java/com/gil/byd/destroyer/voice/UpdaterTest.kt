package com.gil.byd.destroyer.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class UpdaterTest {
    private fun release(tag: String, pre: Boolean, apk: Boolean = true, draft: Boolean = false) =
        """{"tag_name":"$tag","body":"Install: download it.\n\n**What's new**\n- Fix in $tag","prerelease":$pre,"draft":$draft,"assets":[${if (apk) """{"name":"BYD-Destroyer-Voice-$tag.apk","browser_download_url":"https://x/$tag.apk"}""" else ""}]}"""
    private val list = "[" + listOf(release("v1.4.0.dev-2", true), release("v1.4.0.dev-1", true), release("v1.3.2", false),
        release("v1.5.0", false, draft = true), release("v1.3.1", false, apk = false)).joinToString(",") + "]"

    @Test fun order() {
        assertTrue(Updater.newer("1.3.2", "1.3.1")); assertTrue(Updater.newer("1.3.0", "1.3.0.dev-2"))
        assertTrue(Updater.newer("1.3.0.dev-2", "1.3.0.dev-1")); assertTrue(Updater.newer("1.4.0.dev-1", "1.3.2"))
        assertTrue(Updater.newer("1.10.0", "1.9.9")); assertEquals(0, Updater.compare("1.3.2", "1.3.2"))
    }

    @Test fun changelog() {
        assertEquals("• New: the voice (a name by someone)", Updater.clean("- **New:** the voice ([a name](https://x.y/z) by someone)"))
        assertEquals("1.3.2\nWhat's new\n• Fix in v1.3.2", Updater.whatsNew(list, test = false, current = "1.3.1"))
        val test = Updater.whatsNew(list, test = true, current = "1.3.2")
        assertTrue(test, test.startsWith("1.4.0.dev-2") && test.contains("1.4.0.dev-1") && !test.contains("1.3.2"))
    }

    @Test fun nothingLeftBehind() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val apk = java.io.File(app.cacheDir, "update.apk")
        val part = java.io.File(apk.path + ".part")
        val prefs = app.getSharedPreferences("update", android.content.Context.MODE_PRIVATE)
        apk.writeText("x"); prefs.edit().putString("ready", "1.4.2").apply()
        Updater.cleanUp(app, current = "1.4.1")
        assertTrue("not installed yet: kept", apk.exists())
        Updater.cleanUp(app, current = "1.4.2")
        assertTrue("installed: deleted", !apk.exists() && prefs.getString("ready", null) == null)
        apk.writeText("x"); part.writeText("x")
        Updater.cleanUp(app, current = "1.4.2")
        assertTrue("left over: deleted", !apk.exists() && !part.exists())
    }

    /** Pretends that this version of the app is installed. */
    private fun installed(name: String, code: Long) = org.robolectric.RuntimeEnvironment.getApplication().let { app ->
        org.robolectric.Shadows.shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).apply { versionName = name; longVersionCode = code }
    }

    /** Test versions switched off: the one already downloaded isn't offered any more, a regular one still is. */
    @Test fun aTestVersionGoesWithItsSwitch() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val apk = java.io.File(app.cacheDir, "update.apk").apply { writeText("x") }
        val prefs = app.getSharedPreferences("update", 0)
        installed("1.8.9", 10_809_999)
        prefs.edit().putString("ready", "99.0.0.dev-1").commit()
        Updater.setTestVersions(app, true); assertEquals("99.0.0.dev-1", Updater.ready(app))
        Updater.setTestVersions(app, false); assertNull(Updater.ready(app))
        Updater.cleanUp(app); assertTrue("deleted", !apk.exists())
        apk.writeText("x"); prefs.edit().putString("ready", "99.0.0").commit(); assertEquals("99.0.0", Updater.ready(app))
    }

    /** Opening the app during a download used to delete the file it was downloading into. */
    @Test fun nothingDeletedWhileACheckRuns() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val apk = java.io.File(app.cacheDir, "update.apk")
        val part = java.io.File(apk.path + ".part")
        apk.writeText("x"); part.writeText("x")
        // The clean-up on another thread than the check, as in the app (the lock lets its own thread in).
        fun cleanUp() = kotlin.concurrent.thread { Updater.cleanUp(app, current = "1.4.2") }.join(5_000)
        Updater.checking.lock()
        try { cleanUp() } finally { Updater.checking.unlock() }
        assertTrue("a check is running: kept", apk.exists() && part.exists())
        cleanUp()
        assertTrue("the check is over: deleted", !apk.exists() && !part.exists())
    }

    /** Any app can open the screen: only the answer with the secret of our own install may open another one. */
    @Test fun onlyAndroidsOwnInstallAnswerCounts() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val answer = android.content.Intent(Updater.ACTION_INSTALLED)
        assertTrue("nothing being installed", !Updater.genuine(app, answer))
        app.getSharedPreferences("update", 0).edit().putString("ticket", "abc").commit()
        assertTrue("no secret", !Updater.genuine(app, answer))
        assertTrue("another secret", !Updater.genuine(app, answer.putExtra("ticket", "abd")))
        assertNull("nor is it said to have failed", Updater.result(app, answer))
        assertTrue(Updater.genuine(app, answer.putExtra("ticket", "abc")))
    }

    /** The car wasn't online yet: the check may be done again after 15 minutes, not only the next day (20 hours). */
    @Test fun noAnswerIsTriedAgainSoon() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        Updater.soonAgain(app)
        val left = app.getSharedPreferences("update", 0).getLong("checked", 0) + 20 * 3_600_000L - System.currentTimeMillis()
        assertTrue("$left ms", left in 14 * 60_000L..15 * 60_000L)
    }

    @Test fun regularOrTest() {
        assertEquals("1.3.2", Updater.pick(list, test = false)!!.version)
        assertEquals("1.4.0.dev-2", Updater.pick(list, test = true)!!.version)
        assertEquals("https://x/v1.4.0.dev-2.apk", Updater.pick(list, test = true)!!.apk)
        assertNull(Updater.pick("[]", false))
    }

    /** What is said about updates is in the app's language, also when no screen is open. */
    @Test fun inTheAppsLanguage() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        Lang.choose(app, "es")
        try { assertEquals("No hay nada que instalar. Toca Buscar ahora.", Updater.install(app)) } finally { Lang.choose(app, "") }
    }
}
