package com.gil.byd.destroyer.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Stops a voice at once, also in the middle of making a sentence (Maps cancels a direction that is no longer right). */
class Stopper {
    @Volatile var stopped = false
        private set
    private var running: OrtSession.RunOptions? = null

    @Synchronized fun stop() { stopped = true; running?.setTerminate(true) }
    @Synchronized internal fun begin(o: OrtSession.RunOptions) { running = o; if (stopped) o.setTerminate(true) }
    @Synchronized internal fun end() { running = null }
}

/** One Piper voice (VITS, .onnx) in memory. */
class PiperModel(file: File, private val config: VoiceConfig) : AutoCloseable {
    companion object {
        /** ONNX Runtime with its telemetry to Microsoft off (it's on by default; also removed in the manifest), as in BYD Destroyer Assistant. */
        private val env: OrtEnvironment by lazy {
            try { android.system.Os.setenv("ORT_DISABLE_TELEMETRY", "1", true) } catch (_: Throwable) {}
            OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
        }
    }

    private val session: OrtSession = OrtSession.SessionOptions().use { o ->
        // Half the cores: the map keeps the others.
        o.setIntraOpNumThreads((Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))
        o.setInterOpNumThreads(1)
        o.addConfigEntry("mlas.disable_kleidiai", "1")      // wrong results on arm64 otherwise (LiveKit's report, see the Assistant)
        o.addConfigEntry("session.set_denormal_as_zero", "1")
        try { env.createSession(file.path, o) } catch (e: OrtException) { throw BadVoice("The voice file can't be opened. It may be damaged or only partly downloaded.") }
    }

    init {
        if (!session.inputNames.containsAll(listOf("input", "input_lengths", "scales"))) {
            session.close()
            throw BadVoice("This .onnx file isn't a Piper voice.")
        }
    }

    /** The sound of one sentence, -1..1; null when stopped. */
    fun make(numbers: LongArray, speaker: Int, noise: Float, length: Float, noiseW: Float, stopper: Stopper): FloatArray? {
        val inputs = LinkedHashMap<String, OnnxTensor>()
        try {
            inputs["input"] = OnnxTensor.createTensor(env, LongBuffer.wrap(numbers), longArrayOf(1, numbers.size.toLong()))
            inputs["input_lengths"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(numbers.size.toLong())), longArrayOf(1))
            inputs["scales"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(noise, length, noiseW)), longArrayOf(3))
            if ("sid" in session.inputNames) inputs["sid"] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(speaker.toLong())), longArrayOf(1))
            OrtSession.RunOptions().use { run ->
                stopper.begin(run)
                try {
                    session.run(inputs, session.outputNames, run).use { r ->
                        val b = (r[0] as OnnxTensor).floatBuffer
                        return FloatArray(b.remaining()).also { b.get(it) }
                    }
                } catch (e: OrtException) {
                    if (stopper.stopped) return null
                    throw e
                } finally { stopper.end() }
            }
        } finally { inputs.values.forEach { it.close() } }
    }

    override fun close() = session.close()
}
