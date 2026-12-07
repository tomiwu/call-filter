package io.github.tomiwu.callfilter.core

import arrow.core.Either
import arrow.core.toOption

/** Text field of a Vosk recognizer JSON result. */
enum class VoskField(
    val jsonName: String,
) {
    /** Text of a finished utterance (`result`). */
    Final("text"),

    /** Text of the running utterance (`partialResult`). */
    Partial("partial"),
    ;

    internal val pattern = Regex(""""$jsonName"\s*:\s*"((?:[^"\\]|\\.)*)"""")
}

private val UNESCAPE = Regex("""\\(u[0-9a-fA-F]{4}|.)""")
private const val UNICODE_ESCAPE_LENGTH = 5
private const val HEX_RADIX = 16

private val SIMPLE_ESCAPES =
    mapOf("n" to "\n", "t" to "\t", "r" to "\r", "b" to "\b", "f" to "\u000C")

/** Reads one text field from Vosk JSON, for example `{"partial" : "dzień"}`. No JSON library needed. */
fun voskText(
    json: String,
    field: VoskField,
): Either<CallFilterError, String> =
    field.pattern
        .find(json)
        .toOption()
        .map { match -> unescapeJsonString(match.groupValues[1]) }
        .toEither { CallFilterError.InvalidTranscript("vosk json has no ${field.jsonName} field") }

private fun unescapeJsonString(raw: String): String =
    UNESCAPE.replace(raw) { match -> unescapeOne(match.groupValues[1]) }

private fun unescapeOne(code: String): String = SIMPLE_ESCAPES[code] ?: unicodeOrLiteral(code)

private fun unicodeOrLiteral(code: String): String =
    if (code.length == UNICODE_ESCAPE_LENGTH) {
        code
            .drop(1)
            .toInt(HEX_RADIX)
            .toChar()
            .toString()
    } else {
        code
    }
