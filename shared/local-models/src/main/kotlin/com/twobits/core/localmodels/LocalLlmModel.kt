package com.twobits.core.localmodels

/**
 * The value every model was implicitly given before [LocalLlmModel.maxContextTokens] existed.
 *
 * It has no provenance: it was picked to be larger than whatever the library's own default was, not
 * from any bundle's published configuration, and on the evidence so far it is **not known to be
 * correct for any model here**. It stays only as a named reference point for entries that have not
 * been measured — [LocalLlmModel.maxContextTokens] has no default, so choosing it is deliberate at
 * each site rather than inherited silently.
 */
const val DEFAULT_MAX_CONTEXT_TOKENS = 4096

/**
 * `litert-community` on HuggingFace hosts pre-converted `.litertlm` bundles published for direct
 * app consumption (unlike Google's own `google/gemma-*` repos, which sit behind a license
 * click-through and 401 on a plain unauthenticated GET — see the GEMMA_3N history below), so each
 * app can download these the same way Scrybe's Whisper archives already work. Apache-2.0 licensed.
 *
 * Shared across Scrybe, Shelf Snap, and PriceDrop — unlike [LocalWhisperModel] (Scrybe-only) or
 * Shelf Snap's own vision model, all three apps want the literal same on-device text models, so
 * this is the deliberate exception to keeping model inventories app-owned (see
 * [TwoBitsLocalModels]'s doc comment): one spec avoids three copies of the same URLs/hashes
 * drifting out of sync.
 *
 * VERIFIED: every catalog URL is an unauthenticated byte-range download from Hugging Face. Gemma
 * 3's generic artifacts are deliberately not listed: their repository pages are public but their
 * file bytes return HTTP 401 without accepting Google's license. The replacements below are
 * generic (not chip-specific) `.litertlm` bundles intended for LiteRT-LM's CPU backend on ordinary
 * Android devices. Every entry carries the SHA-256 that Hugging Face publishes for its file, so a
 * file replaced upstream fails the download's check instead of reaching the runtime (the opt-in
 * `LiveCatalogDownloadTest` compares them against Hugging Face). These bundles need LiteRT-LM
 * 0.20.x: the Gemma 4 files republished on 14 Dec 2026 do not load on 0.16.1.
 *
 * [visionCapable] gates which entries [Shelf Snap's vision picker][LocalModelTask.VISION] offers:
 * GEMMA_4_E2B/E4B, the only entries ever used for on-device vision (`generateWithImage()`), and
 * QWEN_3_5_2B_VL, whose vision was checked off the phone only (LiteRT-LM 0.20.1, 15 Dec 2026). All
 * of it is EXPERIMENTAL per Shelf Snap's own AI config screen copy. The text-only entries default
 * to `false` rather than risk silently offering a model that can't actually take an image input.
 *
 * A Gemma 3n fallback (for the widespread Gemma 4 + LiteRT-LM stability reports — see PR #147's
 * review) was attempted twice and reverted twice — see PR #148/#149's history. Both `.../resolve/
 * main/gemma-3n-E2B-it-int4.litertlm` and the plain (no `-int4`) filename under `google/gemma-3n-
 * *-it-litert-lm` returned HTTP 401 on a real device: the repo's browsable page and file listing
 * are public, but `google/gemma-3n-*` sits behind a HuggingFace license click-through that gates
 * the actual file bytes — a plain unauthenticated GET, the only kind
 * [LocalModelAcquisition.DownloadFile] supports, can't get past that regardless of filename.
 * `litert-community` has no equivalent Gemma 3n `.litertlm` repo. Re-add only once either (a) an
 * unauthenticated mirror exists, verified against a real download — not just a reachable-looking
 * page — or (b) [LocalModelAcquisition.ImportFile] (defined, but not yet wired into any app's
 * download UI) is built out so this can route through manual SAF import instead of a direct
 * download.
 */
enum class LocalLlmModel(
    override val displayName: String,
    override val description: String,
    val fileName: String,
    override val sizeLabel: String,
    val downloadUrl: String,
    val huggingFacePageUrl: String,
    override val family: LocalModelFamily,
    val visionCapable: Boolean = false,
    val sha256: String? = null,
    /**
     * The largest context window (prompt + image soft tokens + response) this bundle can actually
     * serve. A `.litertlm` bundle bakes its KV cache size in at conversion time — `ekv1280` in a
     * file name states it outright — and asking for more than it was built for is answered by the
     * native runtime with a process abort, not an exception. [DEFAULT_MAX_CONTEXT_TOKENS] is the
     * value every model was implicitly given before this was per-model; it is kept for the bundles
     * whose real limit has not been confirmed against their published config, so their behavior is
     * unchanged.
     */
    val maxContextTokens: Int,
) : LocalModelSpec {
    GEMMA_4_E2B(
        displayName = "Gemma 4 E2B",
        description = "Fastest on-device inference",
        fileName = "gemma-4-E2B-it.litertlm",
        sizeLabel = "~2.5 GB",
        downloadUrl =
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/" +
                "gemma-4-E2B-it.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm",
        family = LocalModelFamily.GEMMA,
        visionCapable = true,
        sha256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
        // Not measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    GEMMA_4_E4B(
        displayName = "Gemma 4 E4B",
        description = "Better quality · requires 4 GB+ RAM",
        fileName = "gemma-4-E4B-it.litertlm",
        sizeLabel = "~3.5 GB",
        downloadUrl =
            "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/" +
                "gemma-4-E4B-it.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm",
        family = LocalModelFamily.GEMMA,
        visionCapable = true,
        sha256 = "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d",
        // Not measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    QWEN_3_0_6B(
        displayName = "Qwen 3 0.6B",
        description = "Small and fast — good for lower-RAM devices",
        // The older `qwen3_0.6b_q4_block32_ekv1280.litertlm` (Qwen3-0.6B-int4 repo) fails on
        // LiteRT-LM 0.20.1 with "Failed to apply template", so this entry moved to the newer
        // bundle from the Qwen3-0.6B repo. A copy of the old file left on a phone is an orphan.
        fileName = "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
        sizeLabel = "~344 MB",
        downloadUrl =
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/" +
                "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/Qwen3-0.6B",
        family = LocalModelFamily.QWEN,
        sha256 = "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0",
        // Ran at a 4096-token budget off the phone on LiteRT-LM 0.20.1 (15 Dec 2026), but not
        // measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    SMOLLM2_360M(
        displayName = "SmolLM2 360M",
        description = "Compact general-purpose alternative for constrained devices",
        fileName = "SmolLM2_360M_instruct.litertlm",
        sizeLabel = "~374 MB",
        downloadUrl =
            "https://huggingface.co/litert-community/SmolLM2-360M-Instruct/resolve/main/" +
                "SmolLM2_360M_instruct.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/SmolLM2-360M-Instruct",
        family = LocalModelFamily.QWEN,
        sha256 = "8e2834da211b439751af968ed650febdde5a8cb8d88bc6c1a3059f049caa5c2e",
        // Not measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    QWEN_3_1_7B(
        displayName = "Qwen 3 1.7B",
        description = "Different model family — an alternative if Gemma doesn't work well on your device",
        fileName = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
        sizeLabel = "~977 MB",
        downloadUrl =
            "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/" +
                "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/Qwen3-1.7B",
        family = LocalModelFamily.QWEN,
        sha256 = "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8",
        // Not measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    QWEN_3_5_0_8B(
        displayName = "Qwen 3.5 0.8B",
        description = "Newer small model — fuller summaries than Qwen 3 0.6B at a similar speed",
        fileName = "Qwen3.5-0.8B_dynamic_wi8_afp32.litertlm",
        sizeLabel = "~791 MB",
        downloadUrl =
            "https://huggingface.co/litert-community/Qwen3.5-0.8B/resolve/main/" +
                "Qwen3.5-0.8B_dynamic_wi8_afp32.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/Qwen3.5-0.8B",
        family = LocalModelFamily.QWEN,
        sha256 = "63f10ec01fcc6b8fbe36612658593ae99c2b369cada6558f6e18b28ca01824c4",
        // Ran at a 4096-token budget off the phone on LiteRT-LM 0.20.1 (15 Dec 2026), but not
        // measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    QWEN_3_5_2B_VL(
        displayName = "Qwen 3.5 2B Vision",
        description = "Reads photos and text · requires 4 GB+ RAM",
        fileName = "Qwen3.5-2B-VL_int8.litertlm",
        sizeLabel = "~3.2 GB",
        downloadUrl =
            "https://huggingface.co/litert-community/Qwen3.5-2B/resolve/main/" +
                "Qwen3.5-2B-VL_int8.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/Qwen3.5-2B",
        family = LocalModelFamily.QWEN,
        // Off the phone on LiteRT-LM 0.20.1 (15 Dec 2026) it read a product box's model number
        // in full and, unlike Gemma 4 E2B, called an unbranded toy's brand unknown instead of
        // inventing one. Still EXPERIMENTAL on a device, like the Gemma vision entries.
        visionCapable = true,
        sha256 = "90ece8de37537b757ef21075a7d17c14bc11ac29793dada058a5be7c3fe03ccc",
        // Ran at a 4096-token budget off the phone, but not measured against this bundle's
        // published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),

    // Liquid AI's LFM models are under the LFM Open License v1.0, which is free below $10M a year
    // in revenue. The apps don't ship the weights (the user downloads them from Hugging Face), so
    // naming the licence beside the model is the notice. The `_v0200` files are the ones built for
    // LiteRT-LM 0.20; neither entry has been run on a phone or off it yet (16 Dec 2026).
    LFM_2_5_1_2B(
        displayName = "LFM 2.5 1.2B",
        description = "Liquid AI model, quick on phones · LFM Open License",
        fileName = "LFM2.5-1.2B-Instruct_int4_v0200.litertlm",
        sizeLabel = "~737 MB",
        downloadUrl =
            "https://huggingface.co/litert-community/LFM2.5-1.2B-Instruct/resolve/main/" +
                "LFM2.5-1.2B-Instruct_int4_v0200.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/LFM2.5-1.2B-Instruct",
        family = LocalModelFamily.LFM,
        sha256 = "44d1e3d002b84f68fe22ebd5605499d5b4dcfa721f9db0160db1ec7d2519591e",
        // Not measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    LFM_2_5_VL_1_6B(
        displayName = "LFM 2.5 1.6B Vision",
        description = "Liquid AI model that reads photos · LFM Open License",
        fileName = "LFM2.5-VL-1.6B_int4_v0200.litertlm",
        sizeLabel = "~1.3 GB",
        downloadUrl =
            "https://huggingface.co/litert-community/LFM2.5-VL-1.6B/resolve/main/" +
                "LFM2.5-VL-1.6B_int4_v0200.litertlm",
        huggingFacePageUrl = "https://huggingface.co/litert-community/LFM2.5-VL-1.6B",
        family = LocalModelFamily.LFM,
        // EXPERIMENTAL like the other vision entries; its vision has not been checked yet.
        visionCapable = true,
        sha256 = "a219f3a3d513a2e3baf655108347d30050c238c8047f16d95ec95143c75fe402",
        // Not measured against this bundle's published config — see DEFAULT_MAX_CONTEXT_TOKENS.
        maxContextTokens = DEFAULT_MAX_CONTEXT_TOKENS,
    ),
    ;

    override val id: String get() = name
    override val task: LocalModelTask get() = LocalModelTask.TEXT
    override val acquisition: LocalModelAcquisition
        get() = LocalModelAcquisition.DownloadFile(fileName, downloadUrl, huggingFacePageUrl, sha256)

    companion object {
        val default: LocalLlmModel = GEMMA_4_E2B

        fun fromName(name: String): LocalLlmModel = entries.firstOrNull { it.name == name } ?: default

        /**
         * The catalog entry a downloaded file belongs to, or null for a model the user imported
         * themselves. The file name is the only identity a `File` on disk carries, and it is what
         * [maxContextTokens] has to be recovered from at the point a model is actually loaded.
         */
        fun forFileName(fileName: String): LocalLlmModel? = entries.firstOrNull { it.fileName == fileName }
    }
}
