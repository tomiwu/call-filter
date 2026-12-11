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

    /** The silence window did not resolve within [limitMs]. */
    data class SilenceWindowTimedOut(
        val limitMs: Long,
    ) : CallFilterError {
        override val message: String get() = "silence window did not resolve within $limitMs ms"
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

    /** The call ended (the caller hung up) while the screening still ran. */
    data object CallEnded : CallFilterError {
        override val message: String get() = "call ended during the screening"
    }

    /** The call microphone does not record: it did not start, or it returns no samples. */
    data class MicrophoneUnavailable(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "microphone unavailable: $reason"
    }

    /** The greeting player could not start speaker playback. */
    data class GreetingStartFailed(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "greeting start failed: $reason"
    }

    /** The greeting player did not finish playback cleanly. */
    data class GreetingFinishFailed(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "greeting finish failed: $reason"
    }

    /** A bundled greeting asset is missing or too large for the device budget. */
    data class InvalidGreetingAsset(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "invalid greeting asset: $reason"
    }

    /** The speech-to-text edge failed at [stage] (for example start, read, or stop). */
    data class SpeechToTextFailed(
        val stage: String,
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "speech-to-text $stage failed: $reason"
    }

    /** The classifier model file is missing, corrupt, or not of a known version. [reason] holds no file content. */
    data class InvalidModelFile(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "invalid model file: $reason"
    }

    /** A slot table (company, name, cue, reason, hour or minute table) has a row that is not valid. */
    data class InvalidSlotTable(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "invalid slot table: $reason"
    }

    /** The Telegram bot token or chat id is not set. [setting] names the missing item. */
    data class TelegramNotConfigured(
        val setting: String,
    ) : CallFilterError {
        override val message: String get() = "telegram not configured: $setting"
    }

    /** The Telegram send failed. [reason] never holds the token or the request URL. */
    data class TelegramSendFailed(
        val reason: String,
    ) : CallFilterError {
        override val message: String get() = "telegram send failed: $reason"
    }
}
