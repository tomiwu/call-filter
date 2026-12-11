package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import arrow.core.getOrElse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class SlotExtractorsTest {
    private fun slots(text: String): NoteSlots = extractSlots(text, bundledTables())

    @Test
    fun `a courier line gives company, parcel digits and reason`() {
        assertEquals(
            NoteSlots(
                name = None,
                company = Some("DPD"),
                reason = Some("where to leave it"),
                parcel = Some("582124"),
                callbackTime = None,
                callbackNumber = None,
            ),
            slots("dzień dobry dzwonię z dpd paczka numer pięć osiem dwa jeden dwa cztery gdzie ją zostawić"),
        )
    }

    @Test
    fun `a known person line gives name and reason`() {
        assertEquals(
            NoteSlots.EMPTY.copy(name = Some("Marek"), reason = Some("new number")),
            slots("cześć to ja marek zmieniłem numer"),
        )
    }

    @Test
    fun `a loan line gives only the reason`() {
        assertEquals(
            NoteSlots.EMPTY.copy(reason = Some("loan offer")),
            slots("dzwonię z banku mam ofertę taniej pożyczki gotówkowej"),
        )
    }

    @Test
    fun `a callback hour and a callback number are slots`() {
        val result =
            slots("proszę oddzwonić o piętnastej trzydzieści na sześć zero zero jeden dwa trzy cztery pięć sześć")
        assertEquals(Some("15:30"), result.callbackTime)
        assertEquals(Some("600123456"), result.callbackNumber)
    }

    @Test
    fun `a name needs a cue or a known first name`() {
        assertEquals(None, slots("czy jest marek w domu").name)
        assertEquals(None, slots("tu kowalski z orange").name)
        assertEquals(None, slots("mówi pan że paczka").name)
        assertEquals(None, slots("").name)
    }

    @Test
    fun `a lead cue gives a first name and a second word that looks like a surname`() {
        assertEquals(Some("Jan Kowalski"), slots("dzień dobry tu jan kowalski z orange").name)
        assertEquals(Some("Anna Maria"), slots("mówi anna maria").name)
        assertEquals(Some("Ola"), slots("hej mówi ola zmieniłam numer").name)
        assertEquals(Some("Marek"), slots("tu marek dzwonię z nowego numeru").name)
    }

    @Test
    fun `a name never has more than 2 words`() {
        assertEquals(Some("Jan Kowalski"), slots("tu jan kowalski nowak").name)
        assertEquals(Some("Anna Maria"), slots("mówi anna maria ewa").name)
    }

    @Test
    fun `a trail cue gives the name before it`() {
        assertEquals(Some("Marek"), slots("dzień dobry marek przy telefonie").name)
        assertEquals(Some("Jan Kowalski"), slots("jan kowalski z tej strony").name)
        assertEquals(Some("Kasia"), slots("kasia z tej strony dzwonię z nowego numeru").name)
        assertEquals(None, slots("przy telefonie").name)
        assertEquals(None, slots("z tej strony").name)
        assertEquals(None, slots("nowak przy telefonie").name)
    }

    @Test
    fun `a name at the start of the text before a trail cue is found`() {
        assertEquals(Some("Marek"), slots("marek przy telefonie").name)
    }

    @Test
    fun `a lead cue at the end of the text gives no name`() {
        assertEquals(None, slots("dzień dobry tu").name)
    }

    @Test
    fun `companies come from the gazetteer`() {
        assertEquals(Some("InPost"), slots("jestem kurierem inpost").company)
        assertEquals(Some("Poczta Polska"), slots("dzwonię z poczta polska").company)
        assertEquals(Some("PKO"), slots("tu bank pko wykryliśmy transakcję").company)
        assertEquals(Some("T-Mobile"), slots("dzwonię z t mobile").company)
        assertEquals(Some("Clinic"), slots("dzwonię z przychodni").company)
        assertEquals(Some("School"), slots("dzwonię ze szkoły pana syna").company)
        assertEquals(Some("Tax office"), slots("z urzędu skarbowego dzwonię").company)
        assertEquals(Some("Office"), slots("z urzędu gminy dzwonię").company)
        assertEquals(None, slots("dzwonię z domu").company)
    }

    @Test
    fun `a company is matched on whole words`() {
        assertEquals(None, slots("dpdx paczka").company)
    }

    @Test
    fun `reasons come from the first row of the table that matches`() {
        assertEquals(Some("where to leave it"), slots("paczka gdzie ją zostawić").reason)
        assertEquals(Some("delivery"), slots("mam dla pana paczkę").reason)
        assertEquals(Some("appointment"), slots("przypominam o wizycie jutro").reason)
        assertEquals(Some("new number"), slots("mam nowy numer").reason)
        assertEquals(Some("new number"), slots("mój numer się zmienił").reason)
        assertEquals(Some("loan offer"), slots("oferta pożyczki").reason)
        assertEquals(Some("wrong number"), slots("przepraszam pomyliłem numer").reason)
        assertEquals(Some("asks for a code"), slots("proszę podać kod z sms").reason)
        assertEquals(None, slots("halo czy mnie słychać").reason)
    }

    @Test
    fun `the result holds only slot values and not the text`() {
        val text = "tu marek kosmiczny dywan paczka numer jeden dwa trzy cztery pięć sześć siedem czerwony balon"
        val shown = slots(text).toString() + noteRow(NoteContent(CallOutcome.Passed, None, None, slots(text), None))
        assertEquals(false, shown.contains("kosmiczny"))
        assertEquals(false, shown.contains("dywan"))
        assertEquals(false, shown.contains("balon"))
    }

    @Test
    fun `the bundled extractor returns the same slots`() {
        assertEquals(
            NoteSlots.EMPTY.copy(reason = Some("appointment")),
            extractBundledSlots("wizyta jutro").getOrElse { fail(it.message) },
        )
    }
}
