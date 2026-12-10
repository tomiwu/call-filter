package io.github.tomiwu.callfilter.core

import org.junit.jupiter.api.Assertions.fail

/** Cells of one `golden.tsv` row: top class, 7 probabilities, text. */
internal const val GOLDEN_CELLS = 9

internal fun testResource(name: String): ByteArray =
    object {}.javaClass.getResourceAsStream("/$name")?.use { it.readBytes() }
        ?: fail("test resource $name is missing")

/** The rows of `golden.tsv`, each split in [GOLDEN_CELLS] cells. */
internal fun goldenRows(): List<List<String>> =
    String(testResource("golden.tsv"), Charsets.UTF_8)
        .split('\n')
        .filter { it.isNotEmpty() }
        .map { it.split('\t', limit = GOLDEN_CELLS) }
