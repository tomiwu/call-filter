package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NgramFeaturesTest {
    @Test
    fun `a text with two words gives words, a pair and padded character grams`() {
        val expected =
            listOf("w:ab", "w:cd", "b:ab cd") +
                listOf("c:<ab", "c:ab>", "c:<ab>", "c:<cd", "c:cd>", "c:<cd>")
        assertEquals(expected, ngramFeatures("ab cd"))
    }

    @Test
    fun `the text is lower cased and digits and punctuation split tokens`() {
        val features = ngramFeatures("Dzień Dobry, 12 x")
        assertEquals(listOf("w:dzień", "w:dobry", "w:x"), features.filter { it.startsWith("w:") })
        assertEquals(listOf("b:dzień dobry", "b:dobry x"), features.filter { it.startsWith("b:") })
        assertEquals(25, features.count { it.startsWith("c:") })
    }

    @Test
    fun `a blank text or a text without letters has no features`() {
        assertEquals(emptyList<String>(), ngramFeatures(""))
        assertEquals(emptyList<String>(), ngramFeatures("   "))
        assertEquals(emptyList<String>(), ngramFeatures("123 456 789"))
    }

    @Test
    fun `a combining mark after a lower cased letter splits the token like Python does`() {
        assertEquals(listOf("w:i", "w:x", "b:i x", "c:<i>", "c:<x>"), ngramFeatures("İx"))
    }

    @Test
    fun `character grams count code points and not UTF-16 units`() {
        val features = ngramFeatures("😀ab😀cd")
        assertEquals(listOf("w:ab", "w:cd", "b:ab cd"), features.filter { it[0] != 'c' })
        assertEquals(6, features.count { it.startsWith("c:") })
    }

    @Test
    fun `the hash is FNV-1a with the model seed, folded and masked, like Python`() {
        assertEquals(25581, ngramBucket("w:dzień", ModelParts.SEED, 18))
        assertEquals(131422, ngramBucket("b:dzień dobry", ModelParts.SEED, 18))
        assertEquals(195904, ngramBucket("c:<dz", ModelParts.SEED, 18))
        assertEquals(136978, ngramBucket("c:zażółć", ModelParts.SEED, 18))
    }

    @Test
    fun `the number of hash bits limits the bucket`() {
        assertEquals(25581 and 0xFF, ngramBucket("w:dzień", ModelParts.SEED, 8))
    }
}
