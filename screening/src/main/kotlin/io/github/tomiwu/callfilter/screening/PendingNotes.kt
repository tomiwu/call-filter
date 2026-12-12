package io.github.tomiwu.callfilter.screening

import arrow.core.Option
import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.CallOutcome
import io.github.tomiwu.callfilter.core.PassState
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.StoredNote
import io.github.tomiwu.callfilter.core.withOutcome
import java.util.concurrent.ConcurrentHashMap

/**
 * Edge: the notes that wait for their call to leave. A note is kept when the engine knows the decision
 * and saved once, when the call is removed: the system call-log row exists then.
 * A pass-through that ends gives the outcome of the call ("Answered by you", "Caller left", ...). The outcome
 * replaces the outcome of the note when the note is saved, whatever comes first. A caller who left is a missed call.
 * Logs hold the direction and the decision only: never a number.
 */
internal class PendingNotes(
    private val deps: ScreeningDeps,
) {
    private val unsaved = ConcurrentHashMap<Any, StoredNote>()
    private val ends = ConcurrentHashMap<Any, PassState>()

    fun keep(
        call: ScreenedCall,
        number: PhoneNumber,
        note: ScreeningNote,
    ) {
        unsaved[call.key] = StoredNote(CallLogKey(number.e164, call.startedAtMs), note)
    }

    /** The pass-through of the call [key] ended in [state]. It can come before or after the note. */
    fun passEnded(
        key: Any,
        state: PassState,
    ) {
        ends[key] = state
    }

    /** Saves the note of the call [key]. It does nothing when there is none, so a note is saved once. */
    fun save(key: Any) =
        unsaved.remove(key).ifPresent { stored ->
            val end = Option.fromNullable(ends.remove(key))
            val shown =
                end
                    .flatMap { state ->
                        state.outcome
                    }.fold({ stored }) { outcome -> stored.withOutcome(outcome) }
            deps.notes.save(shown).fold(
                { error -> logWarn("calllog", "note not saved: ${error.javaClass.simpleName}") },
                { logStep("calllog", savedLine(shown)) },
            )
            if (end.isSome { state -> state.missed }) deps.markMissed(shown.key)
        }
}

private fun StoredNote.withOutcome(outcome: CallOutcome): StoredNote = copy(note = note.withOutcome(outcome))
