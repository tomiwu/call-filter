package io.github.tomiwu.callfilter.core

import arrow.core.getOrElse
import kotlin.math.roundToInt

private const val MAX_HOUR = 23
private const val MAX_MINUTE = 59
private const val PERCENT = 100
private const val NO_STORAGE_LINE = "No audio or transcript is stored."

/**
 * The lines of the detail screen. A line shows only when it has a value. The last line is always the privacy line.
 */
fun noteDetail(content: NoteContent): List<String> =
    limitSlots(content.slots).let { slots ->
        listOf(
            labelled("Category", categoryText(content)),
            labelled("Outcome", content.outcome.text),
            labelled("Who", whoText(slots)),
            labelled("About", slots.reason.getOrElse { "" }),
            labelled("Parcel or order", slots.parcel.getOrElse { "" }),
            labelled("Call back", callBackText(slots)),
            labelled("Heard", content.heard.fold({ "" }, ::heardText)),
        ).flatten() + NO_STORAGE_LINE
    }

/**
 * The detail lines of a stored note. A note of the classifier gives [noteDetail]. A note that no classifier made
 * (a robocall drop, no greeting) gives its fixed line and the privacy line.
 */
fun noteDetail(note: ScreeningNote): List<String> =
    note.content.fold({ listOf(screeningNoteText(note), NO_STORAGE_LINE) }, ::noteDetail)

private val RING_LABELS = listOf("Category", "Who", "About", "Parcel or order", "Call back")

/**
 * The block of the ring screen (issue #67): category, who, about, parcel and call back. It is [noteDetail] with no
 * outcome (the call is not over), no heard line and no privacy line. A line shows only when it has a value.
 */
fun ringDetail(content: NoteContent): List<String> =
    noteDetail(content).filter { line -> RING_LABELS.any { label -> line.startsWith("$label: ") } }

/** The ring block of a note. A note that no classifier made has no block. */
fun ringDetail(note: ScreeningNote): List<String> = note.content.fold({ emptyList() }, ::ringDetail)

private fun labelled(
    label: String,
    value: String,
): List<String> = if (value.isEmpty()) emptyList() else listOf("$label: $value")

private fun categoryText(content: NoteContent): String =
    content.category.fold({ "" }) { category ->
        category.label + content.confidence.filter { it.isFinite() }.fold({ "" }, { " (${percent(it)} %)" })
    }

private fun percent(confidence: Double): Int = (confidence * PERCENT).roundToInt().coerceIn(0, PERCENT)

private fun callBackText(slots: NoteSlots): String =
    (slots.callbackTime.toList() + slots.callbackNumber.toList()).joinToString(", ")

private fun heardText(heard: HeardInfo): String =
    twoDigits(heard.hour.coerceIn(0, MAX_HOUR)) + ":" + twoDigits(heard.minute.coerceIn(0, MAX_MINUTE)) +
        ", " + heard.seconds.coerceAtLeast(0) + " s"
