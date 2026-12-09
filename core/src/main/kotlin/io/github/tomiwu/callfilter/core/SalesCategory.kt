package io.github.tomiwu.callfilter.core

/** Offline classifier label for calls that should be dropped. */
sealed interface SalesCategory {
    /** Short English words for the owner notice and the host screen. */
    val label: String

    /** The reason in the call-list note, for example "finance offer". It never holds the words of the caller. */
    val noteLabel: String

    data object Marketing : SalesCategory {
        override val label: String = "marketing"
        override val noteLabel: String = "marketing offer"
    }

    data object Finance : SalesCategory {
        override val label: String = "finance"
        override val noteLabel: String = "finance offer"
    }

    data object Sales : SalesCategory {
        override val label: String = "sales"
        override val noteLabel: String = "sales offer"
    }

    data object BankFraud : SalesCategory {
        override val label: String = "bank fraud"
        override val noteLabel: String = "bank fraud"
    }

    /** Obvious auto-dialer detected before the greeting wait finished. */
    data object AutoDialer : SalesCategory {
        override val label: String = "auto-dialer"
        override val noteLabel: String = "auto-dialer"
    }

    /** The caller said nothing that the classifier could use before the listen budget ended. */
    data object Unclear : SalesCategory {
        override val label: String = "unclear"
        override val noteLabel: String = "unclear after ${CLASSIFIER_UNCLEAR_TIMEOUT_MS / UNCLEAR_MS_PER_SECOND} s"
    }
}

private const val UNCLEAR_MS_PER_SECOND = 1_000L
