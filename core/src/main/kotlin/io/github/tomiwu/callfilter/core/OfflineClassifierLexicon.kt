package io.github.tomiwu.callfilter.core

import arrow.core.Option
import arrow.core.some
import arrow.core.toOption

/** Listen budget before an unclear transcript defaults to drop. */
const val CLASSIFIER_UNCLEAR_TIMEOUT_MS: Long = 10_000

internal fun classifyTranscriptText(text: String): Option<CallDecision> =
    normalizeClassifierText(text).let { normalized ->
        passFromNormalized(normalized).fold(
            { dropFromNormalized(normalized) },
            { decision -> decision.some() },
        )
    }

internal fun normalizeClassifierText(text: String): String = text.lowercase()

private fun passFromNormalized(normalized: String): Option<CallDecision> =
    passMatchers
        .firstOrNull { matcher -> normalized.contains(matcher.token) }
        ?.let { matcher -> CallDecision.Pass(matcher.reason) }
        .toOption()

private fun dropFromNormalized(normalized: String): Option<CallDecision> =
    dropMatchers
        .firstOrNull { matcher -> normalized.contains(matcher.token) }
        ?.let { matcher -> CallDecision.Drop(matcher.category) }
        .toOption()

private data class PassMatcher(
    val token: String,
    val reason: PassReason,
)

private data class DropMatcher(
    val token: String,
    val category: SalesCategory,
)

private val passMatchers =
    listOf(
        PassMatcher("kurier", PassReason.Courier),
        PassMatcher("paczk", PassReason.Courier),
        PassMatcher("dostaw", PassReason.Courier),
        PassMatcher("przesyłk", PassReason.Courier),
        PassMatcher("znajom", PassReason.KnowsMe),
        PassMatcher("koleg", PassReason.KnowsMe),
        PassMatcher("pamiętasz", PassReason.KnowsMe),
        PassMatcher("to ja", PassReason.KnowsMe),
        PassMatcher("nowy numer", PassReason.NewNumber),
        PassMatcher("nowego numeru", PassReason.NewNumber),
        PassMatcher("zmieniłem numer", PassReason.NewNumber),
    )

private val dropMatchers =
    listOf(
        DropMatcher("promocj", SalesCategory.Marketing),
        DropMatcher("abonament", SalesCategory.Marketing),
        DropMatcher("marketing", SalesCategory.Marketing),
        DropMatcher("kredyt", SalesCategory.Finance),
        DropMatcher("bank", SalesCategory.Finance),
        DropMatcher("pożyczk", SalesCategory.Finance),
        DropMatcher("finansow", SalesCategory.Finance),
        DropMatcher("ubezpieczeni", SalesCategory.Sales),
        DropMatcher("przedstawiam ofertę", SalesCategory.Sales),
        DropMatcher("sprzedaż", SalesCategory.Sales),
    )
