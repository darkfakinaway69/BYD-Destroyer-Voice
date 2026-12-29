package com.github.csukuangfj.piper.phonemize

/**
 * The native pronunciation part (piper-phonemize with espeak-ng inside, from k2-fsa's build). Package, class and method names are
 * looked up by the library: never rename them. Used through Pronounce.kt only.
 */
class PiperPhonemize private constructor() {
    companion object {
        init { System.loadLibrary("piper-phonemize-jni") }

        @JvmStatic external fun nativeInitialize(dataDir: String): Int
        @JvmStatic external fun nativeText(text: String, voice: String): Long
        @JvmStatic external fun nativeGetNumSentences(handle: Long): Int
        @JvmStatic external fun nativeGetPhonemes(handle: Long, sentenceId: Int): IntArray
        @JvmStatic external fun nativeDestroyResult(handle: Long)
    }
}
