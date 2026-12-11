package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Some
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PolishTextTest {
    private fun hours(text: String) = parseHourWords(text, bundledTables().clock)

    @Test
    fun `normalize lower cases, trims and collapses spaces`() {
        assertEquals("dzień dobry paczka", normalizeSttText("  Dzień   DOBRY\tpaczka \n"))
    }

    @Test
    fun `normalize folds nothing else`() {
        assertEquals("żółć ąę", normalizeSttText("ŻÓŁĆ ĄĘ"))
        assertEquals("a,b. c", normalizeSttText("a,b.  c"))
        assertEquals("", normalizeSttText("   "))
    }

    @Test
    fun `a run of 4 to 6 digit words is a parcel number`() {
        val runs = parseDigitWords("paczka numer pięć osiem dwa jeden dwa cztery gdzie ją zostawić")
        assertEquals(Some("582124"), runs.parcel)
        assertEquals(None, runs.callbackNumber)
    }

    @Test
    fun `a run of 7 to 12 digit words is a callback number`() {
        val runs = parseDigitWords("oddzwoń na pięć zero zero jeden dwa trzy cztery pięć sześć")
        assertEquals(Some("500123456"), runs.callbackNumber)
        assertEquals(None, runs.parcel)
    }

    @Test
    fun `a run that is too short or too long gives no value`() {
        assertEquals(DigitRuns(None, None), parseDigitWords("jeden dwa trzy"))
        assertEquals(DigitRuns(None, None), parseDigitWords(List(31) { "dwa" }.joinToString(" ")))
        assertEquals(DigitRuns(None, None), parseDigitWords("dzień dobry"))
    }

    @Test
    fun `the limits of each run length are exact`() {
        assertEquals(Some("1111"), parseDigitWords("jeden jeden jeden jeden").parcel)
        assertEquals(Some("6".repeat(30)), parseDigitWords(List(30) { "sześć" }.joinToString(" ")).parcel)
        assertEquals(Some("1111111"), parseDigitWords("jeden jeden jeden jeden jeden jeden jeden").callbackNumber)
        assertEquals(Some("4".repeat(12)), parseDigitWords(List(12) { "cztery" }.joinToString(" ")).callbackNumber)
        assertEquals(None, parseDigitWords(List(13) { "cztery" }.joinToString(" ")).callbackNumber)
        assertEquals(Some("4".repeat(13)), parseDigitWords(List(13) { "cztery" }.joinToString(" ")).parcel)
    }

    @Test
    fun `the longest run wins and a tie goes to the first run`() {
        assertEquals(Some("512345"), parseDigitWords("jeden dwa trzy cztery do pięć jeden dwa trzy cztery pięć").parcel)
        assertEquals(Some("1234"), parseDigitWords("jeden dwa trzy cztery a potem pięć sześć siedem osiem").parcel)
    }

    @Test
    fun `a word that is not a digit word ends a run`() {
        assertEquals(None, parseDigitWords("jeden dwa trzy i cztery pięć sześć").parcel)
    }

    @Test
    fun `a parcel run and a callback run come from one text`() {
        val runs =
            parseDigitWords(
                "paczka jeden dwa trzy cztery pięć sześć oddzwoń sześć zero zero jeden dwa trzy cztery pięć sześć",
            )
        assertEquals(DigitRuns(Some("123456"), Some("600123456")), runs)
    }

    @Test
    fun `all digit words map to digits`() {
        val words = "zero jeden dwa trzy cztery pięć sześć siedem osiem dziewięć"
        assertEquals(Some("0123456789"), parseDigitWords(words).callbackNumber)
        assertEquals(Some("2222"), parseDigitWords("dwie dwie dwie dwie").parcel)
    }

    @Test
    fun `an hour word gives HH MM`() {
        assertEquals(Some("15:00"), hours("będę o piętnastej"))
        assertEquals(Some("08:00"), hours("ósmą"))
        assertEquals(Some("12:00"), hours("dwunastej"))
        assertEquals(Some("20:00"), hours("około dwudziestej"))
        assertEquals(Some("02:00"), hours("drugiej"))
    }

    @Test
    fun `minute words follow the hour`() {
        assertEquals(Some("14:30"), hours("o czternastej trzydzieści"))
        assertEquals(Some("10:15"), hours("dziesiątej piętnaście"))
        assertEquals(Some("09:45"), hours("o dziewiątej czterdzieści pięć"))
        assertEquals(Some("09:10"), hours("dziewiątej dziesięć"))
        assertEquals(Some("09:00"), hours("dziewiątej pięć"))
    }

    @Test
    fun `half past is wpół do the next hour`() {
        assertEquals(Some("08:30"), hours("o wpół do dziewiątej"))
        assertEquals(Some("12:30"), hours("wpół do pierwszej"))
    }

    @Test
    fun `twenty and a unit give the evening hours`() {
        assertEquals(Some("21:00"), hours("o dwudziestej pierwszej"))
        assertEquals(Some("22:00"), hours("dwudziestej drugiej"))
        assertEquals(Some("00:00"), hours("dwudziestej czwartej"))
        assertEquals(Some("20:30"), hours("dwudziestej trzydzieści"))
    }

    @Test
    fun `a text without an hour word gives none`() {
        assertEquals(None, hours("rano albo wieczorem"))
        assertEquals(None, hours(""))
        assertEquals(None, hours("wpół do domu"))
        assertEquals(None, hours("wpół"))
    }

    @Test
    fun `the first hour word wins`() {
        assertEquals(Some("10:00"), hours("między dziesiątą a dwunastą"))
    }
}
