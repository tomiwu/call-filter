package io.github.tomiwu.callfilter.core

import arrow.core.Either

/*
 * Slot extractors for the call note (ADR 0008). Fixed tables and simple rules, no model.
 * Each function reads the text and returns slot values only. No function keeps the text.
 */

/** The slots of [text], from [tables]. A value that matches no rule is none. Every value is within its limit. */
fun extractSlots(
    text: String,
    tables: SlotTables,
): NoteSlots =
    sttTokens(text).let { tokens ->
        parseDigitWords(text).let { digits ->
            limitSlots(
                NoteSlots(
                    name = extractName(tokens, tables),
                    company = firstPhrase(tokens, tables.companies),
                    reason = firstPhrase(tokens, tables.reasons),
                    parcel = digits.parcel,
                    callbackTime = parseHourWords(text, tables.clock),
                    callbackNumber = digits.callbackNumber,
                ),
            )
        }
    }

/** [extractSlots] with the tables of the app. It gives an error when a resource file is missing or not valid. */
fun extractBundledSlots(text: String): Either<CallFilterError, NoteSlots> =
    bundledSlotTables.map { tables -> extractSlots(text, tables) }
