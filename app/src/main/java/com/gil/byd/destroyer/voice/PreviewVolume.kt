package com.gil.byd.destroyer.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Which volume the try-outs in this app use (owner, 2026-12-30: navigation is the default). Other apps choose their own. */
enum class PreviewVolume(val label: String, val text: Int) {
    NAVIGATION("Navigation", R.string.volume_navigation), MEDIA("Media", R.string.volume_media);

    companion object {
        /** BYD's own navigation volume, the one Maps and the Assistant use (AudioRoute in the Assistant). */
        private const val BYD_STREAM = 14
        private val flow = MutableStateFlow(NAVIGATION)
        val state: StateFlow<PreviewVolume> get() = flow

        fun init(ctx: Context) { flow.value = entries.firstOrNull { it.name == ctx.getSharedPreferences("voice", 0).getString("preview", null) } ?: NAVIGATION }
        fun set(ctx: Context, v: PreviewVolume) { flow.value = v; ctx.getSharedPreferences("voice", 0).edit().putString("preview", v.name).apply() }

        private fun byd(ctx: Context) = listOf(Build.MANUFACTURER, Build.BRAND).any { it.orEmpty().startsWith("BYD", ignoreCase = true) } &&
            try { ctx.getSystemService(AudioManager::class.java).getStreamMaxVolume(BYD_STREAM) > 0 } catch (_: Exception) { false }

        fun attributes(ctx: Context): AudioAttributes = when {
            flow.value == MEDIA -> speech(AudioAttributes.USAGE_MEDIA)
            byd(ctx) -> AudioAttributes.Builder().setLegacyStreamType(BYD_STREAM).build()
            else -> speech(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        }
        private fun speech(usage: Int) = AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

        /** The volume the volume keys change while this app is open. */
        fun stream(ctx: Context) = if (flow.value == NAVIGATION && byd(ctx)) BYD_STREAM else AudioManager.STREAM_MUSIC
    }
}
