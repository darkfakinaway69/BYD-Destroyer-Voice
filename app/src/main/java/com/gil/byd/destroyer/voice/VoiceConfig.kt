package com.gil.byd.destroyer.voice

import java.util.Locale

/** What the app shows and tells Android of a Piper voice's settings file (.onnx.json). Throws [BadVoice] when it isn't one. */
class VoiceConfig(val sampleRate: Int, val accent: String, val locale: Locale, val speakers: List<String>) {
    companion object {
        fun parse(text: String): VoiceConfig = Core.config(text).let { VoiceConfig(it[0].toInt(), it[1], Locale(it[3], it[4]), it.drop(5)) }
    }
}

/** A file that can't be used as a voice; the message is shown as it is. The core makes these too: never rename. */
class BadVoice(message: String) : Exception(message)
