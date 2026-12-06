package io.github.tomiwu.callfilter.core

/** Whether the incoming call is from a saved contact or an unknown number. */
sealed interface CallerKind {
    /** A number in the device contacts. This call is never screened. */
    data object Contact : CallerKind

    /** A number that is not in contacts. The app may screen this call. */
    data class Unknown(
        val number: PhoneNumber,
    ) : CallerKind
}
