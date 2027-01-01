package com.gil.byd.destroyer.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Starts the voice together with the car and keeps it ready (owner, 2027-01-01: the first answer after a start took 3 s). Maps, the
 * Assistant and Services then don't wait for the app to start and the voice to open. Nothing runs here while nobody speaks: it only
 * keeps the app and its voice in memory, and Android starts it again when the head unit stopped it while asleep.
 */
class KeepReady : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val screenOn = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = open() }

    private val main = Handler(Looper.getMainLooper())
    /** At most once a day, really; asked this often because the car starts before it is online. */
    private val lookForUpdates = object : Runnable { override fun run() { Updater.checkSometimes(this@KeepReady); main.postDelayed(this, 20 * 60_000) } }

    override fun onCreate() {
        super.onCreate()
        VoiceLog.init(this); Voices.init(this); Style.init(this)
        startForeground(ID, notification())
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
        main.postDelayed(lookForUpdates, 60_000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int { open(); return START_STICKY }

    /** Opens the voice in use; nothing to do when it's open already. It may have been closed while Android was short of memory. */
    private fun open() = worker.execute { Voices.current()?.let { Speech.prepare(this, it) } }

    override fun onDestroy() { main.removeCallbacks(lookForUpdates); unregisterReceiver(screenOn); worker.shutdown(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    /** Android wants one for an app that keeps running: silent, and without an icon at the top of the screen. */
    private fun notification(): Notification {
        val words = Lang.words(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, words.getString(R.string.keep_ready), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_ready).setContentTitle("BYD Destroyer Voice").setContentText(words.getString(R.string.keep_ready))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).setShowWhen(false).build()
    }

    companion object {
        private const val CHANNEL = "ready"
        private const val ID = 1
        fun start(ctx: Context) { try { ctx.startForegroundService(Intent(ctx, KeepReady::class.java)) } catch (e: Exception) { VoiceLog.add("Couldn't stay ready: $e") } }
    }
}

/** The car started, or the app was updated. */
class StartWithCar : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        VoiceLog.init(ctx)
        VoiceLog.add(if (intent.action == Intent.ACTION_BOOT_COMPLETED) "Started with the car" else "Started after an update")
        KeepReady.start(ctx)
    }
}
