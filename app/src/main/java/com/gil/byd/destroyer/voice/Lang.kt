package com.gil.byd.destroyer.voice

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The app's language: the device's, or one picked in App › App language. The same languages and picker as BYD Destroyer Assistant
 * (owner, 2026-12-30). It's only what the screens show: which languages the voices speak has nothing to do with it.
 */
object Lang {
    /** "" = the device's language; otherwise a language tag like "es". */
    fun chosen(ctx: Context): String = ctx.getSharedPreferences("voice", 0).getString("language", "") ?: ""
    fun choose(ctx: Context, tag: String) = ctx.getSharedPreferences("voice", 0).edit().putString("language", tag).apply()

    /** Only the language, so the rest (dark, turned, bigger text) still follows the device; null = nothing to change. */
    fun only(tag: String): Configuration? = if (tag.isEmpty()) null else Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(tag)) }

    /** [ctx] with the app's own language, for what is said outside a screen. */
    fun words(ctx: Context): Context = only(chosen(ctx))?.let(ctx::createConfigurationContext) ?: ctx

    fun available(ctx: Context): List<String> = ctx.resources.getStringArray(R.array.app_languages).toList()

    /** A language's own name, e.g. "Español". */
    fun name(tag: String): String {
        if (tag == "id") return "Bahasa Indonesia"      // Android says only "Indonesia"
        val l = Locale.forLanguageTag(tag)
        return l.getDisplayName(l).replaceFirstChar { if (it.isLowerCase()) it.titlecase(l) else it.toString() }
    }

    /** A voice's language, in the words of the screen's own language. */
    fun ofVoice(ctx: Context, l: Locale): String = Locale.forLanguageTag(ctx.getString(R.string.this_language)).let { shown -> l.getDisplayName(shown).replaceFirstChar { it.titlecase(shown) } }
}
