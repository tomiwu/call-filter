package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CallNoteTest {
    private fun content(
        outcome: CallOutcome = CallOutcome.Passed,
        category: CallerCategory? = null,
        slots: NoteSlots = NoteSlots.EMPTY,
    ): NoteContent =
        NoteContent(
            outcome = outcome,
            category = arrow.core.Option.fromNullable(category),
            confidence = None,
            slots = slots,
            heard = None,
        )

    private fun slotsOf(text: String): NoteSlots = extractSlots(text, bundledTables())

    @Test
    fun `the courier example gives the exact row`() {
        val slots = slotsOf("dzwonię z dpd paczka numer pięć osiem dwa jeden dwa cztery gdzie ją zostawić")
        assertEquals(
            "Passed · Courier · DPD · parcel 582124, where to leave it",
            noteRow(content(category = CallerCategory.Courier, slots = slots)),
        )
    }

    @Test
    fun `the known person example gives the exact row`() {
        val slots = slotsOf("to ja marek zmieniłem numer")
        assertEquals(
            "Passed · Known person · Marek · new number",
            noteRow(content(category = CallerCategory.KnownPerson, slots = slots)),
        )
    }

    @Test
    fun `the finance example gives the exact row`() {
        val slots = slotsOf("dzwonię z banku mamy dla pana pożyczkę")
        assertEquals(
            "Dropped · Finance offer · loan offer",
            noteRow(content(outcome = CallOutcome.Dropped, category = CallerCategory.Finance, slots = slots)),
        )
    }

    @Test
    fun `empty fields are skipped`() {
        assertEquals("No answer", noteRow(content(outcome = CallOutcome.NoAnswer)))
        assertEquals("Caller left · Other", noteRow(content(CallOutcome.CallerLeft, CallerCategory.Other)))
        assertEquals(
            "Answered by you · DPD",
            noteRow(content(CallOutcome.AnsweredByYou, slots = NoteSlots.EMPTY.copy(company = Some("DPD")))),
        )
        assertEquals(
            "Declined by you · parcel 12345",
            noteRow(content(CallOutcome.DeclinedByYou, slots = NoteSlots.EMPTY.copy(parcel = Some("12345")))),
        )
    }

    @Test
    fun `name and company show together`() {
        val slots = NoteSlots.EMPTY.copy(name = Some("Marek"), company = Some("DPD"))
        assertEquals("Unclear, passed · Marek (DPD)", noteRow(content(CallOutcome.UnclearPassed, slots = slots)))
    }

    @Test
    fun `each outcome has its text`() {
        assertEquals(
            listOf(
                "Passed",
                "Dropped",
                "Unclear, passed",
                "Answered by you",
                "Declined by you",
                "No answer",
                "Caller left",
            ),
            CallOutcome.entries.map { it.text },
        )
    }

    @Test
    fun `a long About part is cut with an ellipsis and the row has 70 characters`() {
        val slots =
            NoteSlots.EMPTY.copy(
                company = Some("DPD"),
                reason = Some("where to leave it"),
                parcel = Some("1".repeat(30)),
            )
        val row = noteRow(content(category = CallerCategory.Courier, slots = slots))
        assertEquals(MAX_ROW_CHARS, row.length)
        assertTrue(row.startsWith("Passed · Courier · DPD · parcel 111111"))
        assertTrue(row.endsWith("…"))
    }

    @Test
    fun `a row that fits is not cut`() {
        val slots = NoteSlots.EMPTY.copy(name = Some("Marek"), reason = Some("where to leave it"))
        val row = noteRow(content(category = CallerCategory.KnownPerson, slots = slots))
        assertEquals("Passed · Known person · Marek · where to leave it", row)
    }

    @Test
    fun `the Who part is cut when there is no room for About`() {
        val slots =
            NoteSlots.EMPTY.copy(
                name = Some("Aleksander Wojciechowski-Nowakowski".replace('-', ' ')),
                company = Some("Credit Agricole Bank Polska"),
                reason = Some("asks to install an app"),
            )
        val row = noteRow(content(CallOutcome.UnclearPassed, CallerCategory.BankFraud, slots))
        assertTrue(row.length <= MAX_ROW_CHARS, row)
        assertTrue(row.startsWith("Unclear, passed · Bank fraud · Aleksander Wojciechowski ("), row)
        assertTrue(row.endsWith("…"), row)
    }

    @Test
    fun `a slot that is over its limit is not shown`() {
        val slots =
            NoteSlots(
                name = Some("Jan Maria Kowalski"),
                company = Some("C".repeat(31)),
                reason = Some("r".repeat(41)),
                parcel = Some("1".repeat(31)),
                callbackTime = Some("25:00"),
                callbackNumber = Some("1".repeat(13)),
            )
        val limited = limitSlots(slots)
        assertEquals(Some("Jan Maria"), limited.name)
        assertEquals(NoteSlots.EMPTY.copy(name = Some("Jan Maria")), limited)
    }

    @Test
    fun `a value that is not in the shape of its field is not shown`() {
        val slots =
            NoteSlots(
                name = Some("jan 4kowalski"),
                company = Some("<b>x</b>"),
                reason = Some("hello\nworld"),
                parcel = Some("12a45"),
                callbackTime = Some("1:5"),
                callbackNumber = Some("123456"),
            )
        assertEquals(NoteSlots.EMPTY, limitSlots(slots))
    }

    @Test
    fun `values at the limit stay`() {
        val slots =
            NoteSlots(
                name = Some("Jan Kowalski"),
                company = Some("C".repeat(30)),
                reason = Some("r".repeat(40)),
                parcel = Some("1".repeat(30)),
                callbackTime = Some("23:59"),
                callbackNumber = Some("1".repeat(12)),
            )
        assertEquals(slots, limitSlots(slots))
    }

    @Test
    fun `no row is ever longer than 70 characters`() {
        val names = listOf("Ola", "Aleksander Wojciechowski")
        val companies = listOf("DPD", "C".repeat(30))
        val reasons = listOf("new number", "r".repeat(40))
        val parcels = listOf("1234", "9".repeat(30))
        val rows =
            names.flatMap { name ->
                companies.flatMap { company ->
                    reasons.flatMap { reason ->
                        parcels.flatMap { parcel ->
                            CallOutcome.entries.map { outcome ->
                                val slots = NoteSlots.EMPTY.copy(Some(name), Some(company), Some(reason), Some(parcel))
                                noteRow(content(outcome, CallerCategory.ClinicOrOffice, slots))
                            }
                        }
                    }
                }
            }
        assertEquals(2 * 2 * 2 * 2 * CallOutcome.entries.size, rows.size)
        assertTrue(rows.all { it.length <= MAX_ROW_CHARS }, rows.maxBy { it.length })
    }

    private val fullSlots =
        NoteSlots(
            name = Some("Marek"),
            company = Some("DPD"),
            reason = Some("where to leave it"),
            parcel = Some("582124"),
            callbackTime = Some("15:30"),
            callbackNumber = Some("600123456"),
        )

    @Test
    fun `the detail screen shows each line that has a value`() {
        val full =
            NoteContent(
                outcome = CallOutcome.Passed,
                category = Some(CallerCategory.Courier),
                confidence = Some(0.874),
                slots = fullSlots,
                heard = Some(HeardInfo(hour = 9, minute = 5, seconds = 12)),
            )
        assertEquals(
            listOf(
                "Category: Courier (87 %)",
                "Outcome: Passed",
                "Who: Marek (DPD)",
                "About: where to leave it",
                "Parcel or order: 582124",
                "Call back: 15:30, 600123456",
                "Heard: 09:05, 12 s",
                "No audio or transcript is stored.",
            ),
            noteDetail(full),
        )
    }

    @Test
    fun `the detail screen skips lines without a value`() {
        assertEquals(
            listOf("Outcome: No answer", "No audio or transcript is stored."),
            noteDetail(content(CallOutcome.NoAnswer)),
        )
        val slots = NoteSlots.EMPTY.copy(name = Some("Ola"), callbackTime = Some("08:30"))
        assertEquals(
            listOf(
                "Category: Known person",
                "Outcome: Passed",
                "Who: Ola",
                "Call back: 08:30",
                "No audio or transcript is stored.",
            ),
            noteDetail(content(category = CallerCategory.KnownPerson, slots = slots)),
        )
        val companyOnly = NoteSlots.EMPTY.copy(company = Some("Clinic"), callbackNumber = Some("600123456"))
        assertEquals(
            listOf(
                "Outcome: Passed",
                "Who: Clinic",
                "Call back: 600123456",
                "No audio or transcript is stored.",
            ),
            noteDetail(content(slots = companyOnly)),
        )
    }

    @Test
    fun `the ring detail shows category, who, about, parcel and call back only`() {
        val full =
            NoteContent(
                outcome = CallOutcome.Passed,
                category = Some(CallerCategory.Courier),
                confidence = Some(0.874),
                slots = fullSlots,
                heard = Some(HeardInfo(hour = 9, minute = 5, seconds = 12)),
            )
        assertEquals(
            listOf(
                "Category: Courier (87 %)",
                "Who: Marek (DPD)",
                "About: where to leave it",
                "Parcel or order: 582124",
                "Call back: 15:30, 600123456",
            ),
            ringDetail(full),
        )
    }

    @Test
    fun `the ring detail is empty when the note has no value`() {
        assertEquals(emptyList<String>(), ringDetail(content(CallOutcome.Passed)))
    }

    @Test
    fun `the ring detail of a note without content is empty`() {
        assertEquals(emptyList<String>(), ringDetail(ScreeningNote(NoteDecision.Pass, "courier")))
    }

    @Test
    fun `the ring detail of a note with content is the ring detail of the content`() {
        val note = ScreeningNote(NoteDecision.Pass, "courier", Some(content(category = CallerCategory.Other)))
        assertEquals(listOf("Category: Other"), ringDetail(note))
    }

    @Test
    fun `the detail of a stored note with no content is its fixed line and the privacy line`() {
        assertEquals(
            listOf("Unknown caller: courier (pass)", "No audio or transcript is stored."),
            noteDetail(ScreeningNote(NoteDecision.Pass, "courier")),
        )
    }

    @Test
    fun `the detail of a stored note with content is the detail of the content`() {
        val note = ScreeningNote(NoteDecision.Pass, "courier", Some(content(CallOutcome.NoAnswer)))
        assertEquals(noteDetail(content(CallOutcome.NoAnswer)), noteDetail(note))
    }

    @Test
    fun `the confidence is a whole percent between 0 and 100`() {
        fun line(confidence: Double): String =
            noteDetail(content(category = CallerCategory.Other).copy(confidence = Some(confidence))).first()
        assertEquals("Category: Other (100 %)", line(1.0))
        assertEquals("Category: Other (0 %)", line(0.0))
        assertEquals("Category: Other (100 %)", line(7.0))
        assertEquals("Category: Other (0 %)", line(-3.0))
        assertEquals("Category: Other (86 %)", line(0.855))
        assertEquals("Category: Other", line(Double.NaN))
        assertEquals("Category: Other", line(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `the heard line limits its numbers`() {
        fun line(
            hour: Int,
            minute: Int,
            seconds: Int,
        ): String =
            noteDetail(content().copy(heard = Some(HeardInfo(hour, minute, seconds)))).first { it.startsWith("Heard") }
        assertEquals("Heard: 23:59, 0 s", line(99, 99, -4))
        assertEquals("Heard: 00:00, 120 s", line(-1, -1, 120))
    }

    @Test
    fun `the detail lines hold no transcript`() {
        val text = "tu marek kosmiczny dywan paczka numer jeden dwa trzy cztery pięć sześć siedem czerwony balon"
        val detail = noteDetail(content(slots = slotsOf(text))).joinToString("\n")
        listOf("kosmiczny", "dywan", "balon", "czerwony").forEach { word ->
            assertEquals(false, detail.contains(word))
        }
    }

    @Test
    fun `an outcome is found by its stored name`() {
        CallOutcome.entries.forEach { outcome ->
            assertEquals(Some(outcome), callOutcomeOf(outcome.name))
        }
        assertEquals(None, callOutcomeOf("Missing"))
    }

    @Test
    fun `a category is found by its model key`() {
        CallerCategory.entries.forEach { category ->
            assertEquals(Some(category), categoryOfKey(category.key))
        }
        assertEquals(None, categoryOfKey("courier "))
    }
}
