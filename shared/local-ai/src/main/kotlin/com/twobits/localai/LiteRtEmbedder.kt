package com.twobits.localai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import java.io.Closeable
import java.io.File

/**
 * One loaded on-device embedding model (a `.litertlm` file such as EmbeddingGemma), which turns
 * a piece of text into a normalized vector. Load, use and [close] it inside
 * [LocalInferenceGate.withGate], like any other local model.
 *
 * Keep references to this class out of anything a JVM unit test loads: LiteRT-LM 0.20.1 ships
 * Java 25 bytecode, which the JDK 17 test runtime can't read.
 *
 * CPU only: a text embedding takes tens of milliseconds there, and the CPU keeps the GPU free
 * for a text model. The engine reads at most [MAX_INPUT_TOKENS] tokens per text, so callers cut
 * long text into passages first.
 */
class LiteRtEmbedder(
    modelFile: File,
    cacheDir: File,
    outputSize: Int,
) : Closeable {
    private val engine =
        EmbeddingEngine(
            EmbeddingEngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                cacheDir = cacheDir.apply { mkdirs() }.path,
                maxInputLength = MAX_INPUT_TOKENS,
            ),
        ).apply { initialize() }

    private val options = EmbeddingOptions(normalize = true, outputSize = outputSize)

    fun embed(text: String): FloatArray = engine.computeEmbedding(listOf(InputData.Text(text)), options).embedding

    override fun close() = engine.close()

    private companion object {
        const val MAX_INPUT_TOKENS = 512
    }
}
