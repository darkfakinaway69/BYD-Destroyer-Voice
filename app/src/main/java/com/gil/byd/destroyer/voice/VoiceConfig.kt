package com.gil.byd.destroyer.voice

import org.json.JSONObject
import java.util.Locale

/** What a Piper voice's settings file (.onnx.json) says. Throws [BadVoice] with words for the person when it isn't one. */
class VoiceConfig(
    val sampleRate: Int,
    /** espeak-ng's name for the language and accent, e.g. "en-us". */
    val accent: String,
    /** The voice reads letters instead of sounds: no pronunciation step. */
    val letters: Boolean,
    /** Sound (one Unicode character) → its numbers in the model. */
    val ids: Map<Int, LongArray>,
    val noise: Float, val length: Float, val noiseW: Float,
    val speakers: List<String>,
    val locale: Locale,
) {
    /** The sounds of one sentence as the model wants them: start, then every sound with a blank after it, then end. */
    fun numbers(sounds: IntArray): LongArray {
        val out = ArrayList<Long>(sounds.size * 2 + 4)
        fun put(c: Char) { ids[c.code]?.forEach(out::add) }
        put(START); put(BLANK)
        for (s in sounds) ids[s]?.let { n -> n.forEach(out::add); put(BLANK) }
        put(END)
        return out.toLongArray()
    }

    companion object {
        const val START = '^'
        const val BLANK = '_'
        const val END = '$'

        fun parse(text: String): VoiceConfig {
            val o = try { JSONObject(text) } catch (_: Exception) { throw BadVoice("The settings file can't be read. Download the .onnx.json file again.") }
            val map = o.optJSONObject("phoneme_id_map") ?: throw BadVoice("This isn't a Piper voice: its settings file has no list of sounds.")
            val kind = o.optString("phoneme_type", "espeak").lowercase(Locale.ROOT)
            if (kind != "espeak" && kind != "text") throw BadVoice("This voice needs another kind of pronunciation (\"$kind\"), which this app doesn't have.")
            val ids = HashMap<Int, LongArray>()
            for (key in map.keys()) {
                if (key.isEmpty() || key.codePointCount(0, key.length) != 1) continue
                val a = map.getJSONArray(key)
                ids[key.codePointAt(0)] = LongArray(a.length()) { a.getLong(it) }
            }
            if (START.code !in ids || END.code !in ids || ids.size < 10) throw BadVoice("This isn't a Piper voice: its list of sounds is incomplete.")
            val accent = o.optJSONObject("espeak")?.optString("voice").orEmpty().ifBlank { "en-us" }
            val how = o.optJSONObject("inference") ?: JSONObject()
            val count = o.optInt("num_speakers", 1).coerceAtLeast(1)
            val names = arrayOfNulls<String>(count)
            o.optJSONObject("speaker_id_map")?.let { m -> for (k in m.keys()) m.optInt(k, -1).let { if (it in 0 until count) names[it] = k } }
            return VoiceConfig(
                sampleRate = (o.optJSONObject("audio")?.optInt("sample_rate") ?: 0).takeIf { it in 8000..48000 } ?: 22050,
                accent = accent, letters = kind == "text", ids = ids,
                noise = how.optDouble("noise_scale", 0.667).toFloat(), length = how.optDouble("length_scale", 1.0).toFloat(), noiseW = how.optDouble("noise_w", 0.8).toFloat(),
                speakers = List(count) { names[it] ?: "Speaker ${it + 1}" },
                locale = locale(o.optJSONObject("language")?.optString("code").orEmpty().ifBlank { accent }),
            )
        }

        /** "en_US", "en-gb-x-rp" or "de" as a [Locale] whose country is always a real one (Android asks for its three-letter code). */
        fun locale(code: String): Locale {
            val parts = code.split('-', '_')
            val language = parts[0].lowercase(Locale.ROOT).let { if (it == "cmn") "zh" else it }
            val country = parts.getOrNull(1)?.uppercase(Locale.ROOT)?.takeIf { it in COUNTRIES }
                ?: MAIN[language] ?: language.uppercase(Locale.ROOT).takeIf { it in COUNTRIES } ?: ""
            return Locale(language, country)
        }

        private val COUNTRIES = Locale.getISOCountries().toSet()
        /** The country of a language named without one, where it isn't the same two letters. */
        private val MAIN = mapOf("en" to "US", "es" to "ES", "pt" to "BR", "zh" to "CN", "sv" to "SE", "da" to "DK", "cs" to "CZ", "uk" to "UA", "vi" to "VN",
            "el" to "GR", "fa" to "IR", "ar" to "JO", "ca" to "ES", "ka" to "GE", "kk" to "KZ", "ne" to "NP", "sr" to "RS", "sw" to "CD", "cy" to "GB", "hi" to "IN",
            "ml" to "IN", "te" to "IN", "sl" to "SI", "nb" to "NO", "no" to "NO", "lb" to "LU", "ko" to "KR", "ja" to "JP")
    }
}

/** A file that can't be used as a voice; the message is shown as it is. */
class BadVoice(message: String) : Exception(message)
