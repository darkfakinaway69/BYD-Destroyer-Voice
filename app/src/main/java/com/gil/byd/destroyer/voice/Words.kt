package com.gil.byd.destroyer.voice

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Messages that don't come from a screen (the core's, the importer's, the speech service's) are made in English, and the log keeps them
 * so. A screen shows them through [of], in the app's language. The English text in strings.xml has to be the same words: TextTest checks it.
 */
object Words {
    private val ALL = listOf(
        R.string.m_no_picker, R.string.m_no_browser, R.string.m_cant_open, R.string.m_only_settings, R.string.m_json_missing, R.string.m_no_space, R.string.m_settings_big, R.string.m_not_saved,
        R.string.m_not_brought_why, R.string.m_not_brought, R.string.m_settings_unread, R.string.m_no_sounds, R.string.m_other_kind, R.string.m_few_sounds, R.string.m_damaged, R.string.m_not_piper,
        R.string.m_computer_voice, R.string.m_nvidia, R.string.m_unpack, R.string.m_pick_piper, R.string.m_unknown_language, R.string.m_silent, R.string.m_files_unread, R.string.m_couldnt_speak,
        R.string.m_didnt_work, R.string.m_another_app, R.string.m_comes_with, R.string.m_internal, R.string.m_speaker)
    private var known: List<Pair<Int, Regex>>? = null

    private fun known(ctx: Context) = known ?: ctx.createConfigurationContext(Configuration().apply { fontScale = 0f; setLocale(Locale.ENGLISH) }).let { en ->
        ALL.map { it to Regex(en.getString(it).split("%1\$s").joinToString("(.+)") { part -> Regex.escape(part) }, RegexOption.DOT_MATCHES_ALL) }
    }.also { known = it }

    /** Which message [english] is, with what was filled in; null: not one of ours (a name, a folder). */
    internal fun find(ctx: Context, english: String): Pair<Int, List<String>>? =
        known(ctx).firstNotNullOfOrNull { (id, r) -> r.matchEntire(english)?.let { id to it.groupValues.drop(1) } }

    fun of(ctx: Context, english: String): String = find(ctx, english)?.let { (id, args) -> ctx.getString(id, *args.toTypedArray()) } ?: english

    /** The colours' names, the same as in the Assistant. */
    fun color(ctx: Context, t: AppTheme): String = COLORS[t.id]?.let { ctx.getString(it) } ?: t.label
    private val COLORS = mapOf(
        "nebula" to R.string.color_nebula, "aurora" to R.string.color_aurora, "prism" to R.string.color_prism, "sapphire" to R.string.color_sapphire, "scarlet" to R.string.color_scarlet,
        "tangerine" to R.string.color_tangerine, "gold" to R.string.color_gold, "lime" to R.string.color_lime, "emerald" to R.string.color_emerald, "cyan" to R.string.color_cyan, "blue" to R.string.color_blue,
        "violet" to R.string.color_violet, "magenta" to R.string.color_magenta, "purple" to R.string.color_purple, "pink" to R.string.color_pink, "red" to R.string.color_red, "orange" to R.string.color_orange,
        "yellow" to R.string.color_yellow, "green" to R.string.color_green, "teal" to R.string.color_teal, "sky" to R.string.color_sky, "mono" to R.string.color_mono)
}
