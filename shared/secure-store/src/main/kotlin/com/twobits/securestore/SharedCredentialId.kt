package com.twobits.securestore

/** Registry of credentials shared transparently across all TwoBits apps. */
enum class SharedCredentialId(
    val wireId: String,
) {
    OPENAI("openai"),
    JINA("jina"),
    BRAVE("brave"),
    SEARCHAPI("searchapi"),
    SERPER("serper"),
    FIRECRAWL("firecrawl"),
    COUPON("coupon"),
    RAINFOREST("rainforest"),
    ANTHROPIC("anthropic"),
    GEMINI("gemini"),
    ;

    companion object {
        fun fromWireId(wireId: String): SharedCredentialId? = entries.firstOrNull { it.wireId == wireId }
    }
}
