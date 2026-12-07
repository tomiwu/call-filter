package io.github.tomiwu.callfilter.core

/** A failure that the app can report. Each failure is a value, not an exception. */
sealed interface CallFilterError {
    val message: String

    /** A call to a platform API failed with an exception. */
    data class Unexpected(
        val operation: String,
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "$operation failed: $reason"
    }

    /** A dial string is not valid E.164 for this app. */
    data class InvalidPhoneNumber(
        val raw: String,
    ) : CallFilterError {
        override val message: String get() = "invalid phone number: $raw"
    }

    /** STT text is missing or not usable for classification. */
    data class InvalidTranscript(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "invalid transcript: $reason"
    }

    /** Silence window parameters or timing events are not usable. */
    data class InvalidSilenceWindow(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "invalid silence window: $reason"
    }

    /** Classifier listen duration or timing events are not usable. */
    data class InvalidClassifierListen(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "invalid classifier listen: $reason"
    }

    /** A call policy event does not match the current state. */
    data class InvalidCallPolicy(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "invalid call policy: $reason"
    }
}
