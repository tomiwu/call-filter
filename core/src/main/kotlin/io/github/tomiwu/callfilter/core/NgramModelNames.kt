package io.github.tomiwu.callfilter.core

import arrow.core.Either

private const val NAME_LENGTH_MASK = 0xFF

internal data class Names(
    val values: List<String>,
    val end: Int,
)

/** The class names. A name that runs over the end of the file makes an index error, which is reported here. */
internal fun readNames(
    data: ByteArray,
    header: Header,
): Either<CallFilterError, Names> =
    catching("read class names") {
        (0 until header.classCount).fold(Names(emptyList(), HEADER_SIZE)) { names, _ -> nameAfter(data, names) }
    }.mapLeft { corrupt("file ends inside the class names") }

private fun nameAfter(
    data: ByteArray,
    names: Names,
): Names =
    (data[names.end].toInt() and NAME_LENGTH_MASK).let { length ->
        Names(names.values + String(data, names.end + 1, length, Charsets.UTF_8), names.end + 1 + length)
    }

/** The categories of the names that are known. A name that is not a category key is skipped. */
internal fun categoriesOf(names: Names): List<CallerCategory> =
    names.values.mapNotNull { name -> CallerCategory.entries.find { it.key == name } }

internal fun validateClasses(
    names: Names,
    categories: List<CallerCategory>,
): Either<CallFilterError, Unit> =
    firstFailure(
        (categories.size == names.values.size) to "unknown class name",
        (categories.toSet().size == categories.size) to "class name twice",
    )
