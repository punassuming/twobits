package com.twobits.pricedrop.domain.matching

import com.twobits.pricedrop.data.provider.contracts.ProductSearchRequest
import com.twobits.pricedrop.domain.product.MatchAssessment
import com.twobits.pricedrop.domain.product.MatchClassification
import com.twobits.pricedrop.domain.product.MatchConflict
import com.twobits.pricedrop.domain.product.MatchEvidence
import com.twobits.pricedrop.domain.product.ProductCandidate
import com.twobits.pricedrop.domain.product.ProductIdentity
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

@Singleton
class ProductResolver
    @Inject
    constructor() {
        fun assess(
            request: ProductSearchRequest,
            candidate: ProductCandidate,
        ): MatchAssessment {
            val evidence = mutableListOf<MatchEvidence>()
            val conflicts = mutableListOf<MatchConflict>()
            compareIdentifier("gtin", request.identifiers.gtin, candidate.identity.gtin, 1.0, evidence, conflicts)
            compareIdentifier("upc", request.identifiers.upc, candidate.identity.upc, 1.0, evidence, conflicts)
            compareIdentifier("ean", request.identifiers.ean, candidate.identity.ean, 1.0, evidence, conflicts)
            compareIdentifier("asin", request.identifiers.asin, candidate.identity.asin, 1.0, evidence, conflicts)
            comparePartNumber(
                request.identifiers.manufacturerPartNumber,
                candidate.identity.manufacturerPartNumber,
                request.equivalentPartNumbers,
                evidence,
                conflicts,
            )
            val variantConflicts = variantConflicts(request.query, candidate.title)
            conflicts += variantConflicts
            val titleScore = titleCoverage(request.query, candidate.title)
            if (titleScore > 0.0) {
                evidence += MatchEvidence("title_tokens", 0.65 * titleScore, "${(titleScore * 100).toInt()}% query token coverage")
            }
            if (same(request.identifiers.brand, candidate.identity.brand) && same(request.identifiers.model, candidate.identity.model)) {
                evidence += MatchEvidence("brand_model", 0.8, "Exact normalized brand and model")
            }
            val strongIdentifier = evidence.any { it.signal != "title_tokens" && it.score >= 0.9 }
            val rawScore = if (strongIdentifier) evidence.maxOf { it.score } else evidence.sumOf { it.score }
            val score = if (conflicts.isEmpty()) min(1.0, rawScore) else 0.0
            val classification =
                when {
                    conflicts.isNotEmpty() -> MatchClassification.UNRELATED
                    strongIdentifier && score >= 0.95 -> MatchClassification.EXACT
                    score >= 0.85 -> MatchClassification.HIGH_CONFIDENCE
                    score >= 0.45 -> MatchClassification.POSSIBLE_VARIANT
                    else -> MatchClassification.UNRELATED
                }
            return MatchAssessment(score, classification, evidence, conflicts)
        }

        fun targetFor(request: ProductSearchRequest): ProductIdentity = request.identifiers

        private fun compareIdentifier(
            field: String,
            expected: String?,
            actual: String?,
            weight: Double,
            evidence: MutableList<MatchEvidence>,
            conflicts: MutableList<MatchConflict>,
        ) {
            if (expected.isNullOrBlank() || actual.isNullOrBlank()) return
            if (normalize(expected) == normalize(actual)) {
                evidence += MatchEvidence(field, weight, "Exact $field match")
            } else {
                conflicts += MatchConflict(field, expected, actual)
            }
        }

        /**
         * Model numbers: an exact match is strong evidence. Two kinds of near match are kept but
         * noted rather than merged silently: one the user marked as the same product, and a
         * retailer's own SKU that is the model number plus a suffix (WD40EFZZ-SPCPAN0 for
         * WD40EFZZ). The suffix match scores below a strong identifier, so the product reads as
         * high confidence, not exact. Any other difference is a conflict.
         */
        private fun comparePartNumber(
            expected: String?,
            actual: String?,
            equivalents: Set<String>,
            evidence: MutableList<MatchEvidence>,
            conflicts: MutableList<MatchConflict>,
        ) {
            if (expected.isNullOrBlank() || actual.isNullOrBlank()) return
            val field = "manufacturerPartNumber"
            when {
                normalize(expected) == normalize(actual) -> evidence += MatchEvidence(field, 0.9, "Exact $field match")
                equivalents.any { normalize(it) == normalize(actual) || isRetailerSku(it, actual) } ->
                    evidence += MatchEvidence(field, 0.9, "$actual is marked as the same product as $expected")
                isRetailerSku(expected, actual) ->
                    evidence += MatchEvidence(field, RETAILER_SKU_SCORE, "$actual looks like a retailer's SKU of $expected")
                else -> conflicts += MatchConflict(field, expected, actual)
            }
        }

        /**
         * True when one whole model number is the other plus a separated suffix (WD40EFZZ and
         * WD40EFZZ-SPCPAN0), and the shared part is long enough to mean it. Two numbers that only
         * share a first part (ABCDE-100 and ABCDE-200) are different models.
         */
        private fun isRetailerSku(
            a: String,
            b: String,
        ): Boolean {
            val tokensA = normalize(a).split(' ').filter { it.isNotEmpty() }
            val tokensB = normalize(b).split(' ').filter { it.isNotEmpty() }
            val (shorter, longer) = if (tokensA.size <= tokensB.size) tokensA to tokensB else tokensB to tokensA
            if (shorter.isEmpty() || shorter.size == longer.size) return false
            if (shorter.joinToString("").length < MIN_BASE_MODEL_LENGTH) return false
            return longer.subList(0, shorter.size) == shorter
        }

        private fun same(
            left: String?,
            right: String?,
        ): Boolean = !left.isNullOrBlank() && !right.isNullOrBlank() && normalize(left) == normalize(right)

        private fun titleCoverage(
            query: String,
            title: String,
        ): Double {
            val queryTokens = tokens(query)
            if (queryTokens.isEmpty()) return 0.0
            val titleTokens = tokens(title)
            return queryTokens.count { it in titleTokens }.toDouble() / queryTokens.size
        }

        private fun variantConflicts(
            query: String,
            title: String,
        ): List<MatchConflict> {
            val conflicts = mutableListOf<MatchConflict>()
            compareVariant("capacity", CAPACITY.find(query)?.value, CAPACITY.find(title)?.value, conflicts)
            compareVariant("color", color(query), color(title), conflicts)
            return conflicts
        }

        private fun compareVariant(
            field: String,
            expected: String?,
            actual: String?,
            conflicts: MutableList<MatchConflict>,
        ) {
            if (!expected.isNullOrBlank() && !actual.isNullOrBlank() && normalize(expected) != normalize(actual)) {
                conflicts += MatchConflict(field, expected, actual)
            }
        }

        private fun color(value: String): String? = COLORS.firstOrNull { Regex("\\b$it\\b", RegexOption.IGNORE_CASE).containsMatchIn(value) }

        // A lone digit counts: it is often the model ("fenix 9 pro").
        private fun tokens(value: String): Set<String> = normalize(value).split(' ').filter { (it.length > 1 || it.all(Char::isDigit)) && it !in STOP_WORDS }.toSet()

        /**
         * Lowercase letters and digits only, with accents taken off first, so "fēnix®" reads as
         * "fenix" and not as "f nix" (which made every Garmin fēnix result look unrelated).
         */
        private fun normalize(value: String): String =
            Normalizer
                .normalize(value, Normalizer.Form.NFD)
                .replace(COMBINING_MARKS, "")
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()

        private companion object {
            val CAPACITY = Regex("\\b\\d+\\s?(?:gb|tb)\\b", RegexOption.IGNORE_CASE)
            val COLORS = setOf("black", "white", "blue", "red", "green", "silver", "gold", "gray", "grey", "pink")
            val STOP_WORDS = setOf("the", "and", "for", "with", "new")
            val COMBINING_MARKS = Regex("\\p{Mn}+")
        }
    }

private const val RETAILER_SKU_SCORE = 0.85
private const val MIN_BASE_MODEL_LENGTH = 5
