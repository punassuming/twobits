package com.twobits.localai

import java.io.File

/**
 * What a loaded LiteRT-LM engine was built for, so the next job can tell whether it can use the
 * same engine instead of loading the model again. Kept free of LiteRT-LM types so JVM tests can
 * cover it (LiteRT-LM ships Java 25 bytecode, which the JDK 17 test runtime can't read).
 */
internal data class ResidentModelKey(
    val path: String,
    val fileLength: Long,
    val lastModified: Long,
    val visionBackend: LiteRtBackend?,
    val maxNumTokens: Int,
) {
    /**
     * True when an engine built for this key can serve [request]: the same file, unchanged on
     * disk, a context window at least as large, and the image encoder loaded when one is needed.
     * An engine with an image encoder still serves a text-only request.
     */
    fun canServe(request: ResidentModelKey): Boolean =
        path == request.path &&
            fileLength == request.fileLength &&
            lastModified == request.lastModified &&
            maxNumTokens >= request.maxNumTokens &&
            (request.visionBackend == null || request.visionBackend == visionBackend)

    companion object {
        fun of(
            modelFile: File,
            visionBackend: LiteRtBackend?,
            maxNumTokens: Int,
        ) = ResidentModelKey(
            path = modelFile.absolutePath,
            fileLength = modelFile.length(),
            lastModified = modelFile.lastModified(),
            visionBackend = visionBackend,
            maxNumTokens = maxNumTokens,
        )
    }
}
