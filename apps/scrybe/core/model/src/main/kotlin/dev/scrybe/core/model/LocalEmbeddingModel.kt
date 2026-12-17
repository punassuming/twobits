package dev.scrybe.core.model

import com.twobits.core.localmodels.LocalModelAcquisition
import com.twobits.core.localmodels.LocalModelFamily
import com.twobits.core.localmodels.LocalModelSpec
import com.twobits.core.localmodels.LocalModelTask

/**
 * On-device embedding models for Scrybe's "search by meaning". Each turns a passage of text
 * into a list of numbers, so recordings can be found by what they're about rather than by the
 * exact words typed. Downloaded from a pinned Hugging Face revision and checked by sha256, so a
 * file replaced under `main` can't break or swap the download.
 */
enum class LocalEmbeddingModel(
    override val displayName: String,
    override val description: String,
    override val sizeLabel: String,
    val fileName: String,
    val repo: String,
    val revision: String,
    val sha256: String,
    /** Numbers kept per passage; the model offers 128, 256, 512 or 768. */
    val outputSize: Int,
) : LocalModelSpec {
    EMBEDDING_GEMMA_2_TEXT_270M(
        displayName = "EmbeddingGemma 2 Text",
        description = "Search recordings by meaning · 100+ languages · by Google, Apache 2.0",
        sizeLabel = "~165 MB",
        fileName = "embeddinggemma-2-text-270m.litertlm",
        repo = "litert-community/embeddinggemma-2-text-270m-litert-lm",
        revision = "9be6e8b90982095dc05c2bd162e4b954ee4dbac7",
        sha256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb",
        outputSize = 256,
    ),
    ;

    val downloadUrl: String get() = "https://huggingface.co/$repo/resolve/$revision/$fileName"
    val huggingFacePageUrl: String get() = "https://huggingface.co/$repo"

    override val id: String get() = name
    override val family: LocalModelFamily get() = LocalModelFamily.GEMMA
    override val task: LocalModelTask get() = LocalModelTask.EMBED
    override val acquisition: LocalModelAcquisition
        get() = LocalModelAcquisition.DownloadFile(fileName, downloadUrl, huggingFacePageUrl, sha256)

    companion object {
        val default: LocalEmbeddingModel = EMBEDDING_GEMMA_2_TEXT_270M
    }
}
