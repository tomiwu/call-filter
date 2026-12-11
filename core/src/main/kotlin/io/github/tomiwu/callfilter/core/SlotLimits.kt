package io.github.tomiwu.callfilter.core

import arrow.core.Option

/*
 * The limit of each note slot (ADR 0008). A value that is over its limit or has another shape is not stored.
 * The extractors and the note formatter both use these limits, so no field can hold more than its limit.
 */

internal const val MAX_NAME_WORDS = 2
internal const val MAX_NAME_CHARS = 40
internal const val MAX_COMPANY_CHARS = 30
internal const val MAX_REASON_CHARS = 40

private val NAME_FORMAT = Regex("\\p{L}+( \\p{L}+)?")
internal val COMPANY_FORMAT = Regex("[\\p{L}\\p{N} -]{1,$MAX_COMPANY_CHARS}")
internal val REASON_FORMAT = Regex("[\\p{L} ]{1,$MAX_REASON_CHARS}")
private val PARCEL_FORMAT = Regex("\\d{4,30}")
private val TIME_FORMAT = Regex("([01]\\d|2[0-3]):[0-5]\\d")
private val NUMBER_FORMAT = Regex("\\d{7,12}")

/** Keeps only the values that fit their field. A name is cut to 2 words. Other values are kept or dropped whole. */
fun limitSlots(slots: NoteSlots): NoteSlots =
    NoteSlots(
        name = slots.name.map(::firstNameWords).fits(NAME_FORMAT, MAX_NAME_CHARS),
        company = slots.company.fits(COMPANY_FORMAT, MAX_COMPANY_CHARS),
        reason = slots.reason.fits(REASON_FORMAT, MAX_REASON_CHARS),
        parcel = slots.parcel.fits(PARCEL_FORMAT, Int.MAX_VALUE),
        callbackTime = slots.callbackTime.fits(TIME_FORMAT, Int.MAX_VALUE),
        callbackNumber = slots.callbackNumber.fits(NUMBER_FORMAT, Int.MAX_VALUE),
    )

private fun firstNameWords(name: String): String = name.split(' ').take(MAX_NAME_WORDS).joinToString(" ")

private fun Option<String>.fits(
    format: Regex,
    maxChars: Int,
): Option<String> = filter { it.length <= maxChars && format.matches(it) }
