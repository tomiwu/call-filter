package io.github.tomiwu.callfilter.core

import arrow.core.None
import arrow.core.Option
import arrow.core.Some

/** What the app should do after it knows the caller kind and classifier result. */
sealed interface CallDecision {
    /** The edge command that carries out this decision. */
    val action: CallAction

    /** The line for the call list. A ring (a contact) has none. */
    val note: Option<ScreeningNote>

    /** Let the call ring. Used for contacts only. */
    data object Ring : CallDecision {
        override val action: CallAction = CallAction.Ring
        override val note: Option<ScreeningNote> = None
    }

    data class Drop(
        val category: SalesCategory,
    ) : CallDecision {
        override val action: CallAction get() = CallAction.Drop(category)
        override val note: Option<ScreeningNote> get() = Some(ScreeningNote(NoteDecision.Dropped, category.noteLabel))
    }

    data class Pass(
        val reason: PassReason,
    ) : CallDecision {
        override val action: CallAction get() = CallAction.Pass(reason)
        override val note: Option<ScreeningNote> get() = Some(ScreeningNote(NoteDecision.Pass, reason.label))
    }
}
