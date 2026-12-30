package com.gil.byd.destroyer.voice

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech

/** Android's settings and some apps ask which voices are here before they use an engine; no screen. */
class CheckVoices : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Voices.init(this)
        val have = ArrayList(Voices.list.value.map { v -> listOf(Voices.iso3(v.locale), Voices.country3(v.locale)).filter { it.isNotEmpty() }.joinToString("-") }.distinct())
        setResult(if (have.isEmpty()) TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL else TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, Intent()
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, have).putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, arrayListOf()))
        finish()
    }
}

/** The sentence Android's settings play as an example. */
class SampleText : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(TextToSpeech.LANG_AVAILABLE, Intent().putExtra(TextToSpeech.Engine.EXTRA_SAMPLE_TEXT, Samples.of(intent.getStringExtra("language").orEmpty())))
        finish()
    }
}

object Samples {
    fun of(language: String): String = when (language.lowercase().take(3)) {
        "de", "deu" -> "In 300 Metern rechts abbiegen."
        "es", "spa" -> "En 300 metros, gira a la derecha."
        "fr", "fra" -> "Dans 300 mètres, tournez à droite."
        "it", "ita" -> "Tra 300 metri, svolta a destra."
        "pt", "por" -> "Em 300 metros, vire à direita."
        "nl", "nld" -> "Sla over 300 meter rechtsaf."
        "pl", "pol" -> "Za 300 metrów skręć w prawo."
        "ru", "rus" -> "Через 300 метров поверните направо."
        "id", "in", "ind" -> "Dalam 300 meter, belok kanan."
        "zh", "zho", "chi", "cmn" -> "前方300米右转。"
        "th", "tha" -> "อีก 300 เมตร เลี้ยวขวา"
        "tr", "tur" -> "300 metre sonra sağa dönün."
        else -> "In 300 meters, turn right."
    }

    /** Turn right, roundabout, arrived: in the languages the app itself has. Empty for other voices. */
    fun quick(language: String): List<String> = when (language.lowercase().take(3)) {
        "en", "eng" -> listOf("Turn right.", "At the roundabout, take the second exit.", "You have arrived. Your destination is on the right.")
        "es", "spa" -> listOf("Gira a la derecha.", "En la rotonda, toma la segunda salida.", "Has llegado. Tu destino está a la derecha.")
        "ru", "rus" -> listOf("Поверните направо.", "На круговом движении второй съезд.", "Вы прибыли. Место назначения справа.")
        "zh", "zho", "chi", "cmn" -> listOf("右转。", "进入环岛，走第二个出口。", "您已到达目的地。目的地在右侧。")
        "pt", "por" -> listOf("Vire à direita.", "Na rotatória, pegue a segunda saída.", "Você chegou. Seu destino está à direita.")
        "th", "tha" -> listOf("เลี้ยวขวา", "ที่วงเวียน ใช้ทางออกที่สอง", "คุณมาถึงแล้ว จุดหมายอยู่ทางขวา")
        "id", "in", "ind" -> listOf("Belok kanan.", "Di bundaran, ambil jalan keluar kedua.", "Anda sudah sampai. Tujuan Anda ada di sebelah kanan.")
        else -> emptyList()
    }
}
