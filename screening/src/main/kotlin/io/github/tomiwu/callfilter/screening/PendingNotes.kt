package io.github.tomiwu.callfilter.screening

import io.github.tomiwu.callfilter.app.ifPresent
import io.github.tomiwu.callfilter.app.logStep
import io.github.tomiwu.callfilter.app.logWarn
import io.github.tomiwu.callfilter.core.CallLogKey
import io.github.tomiwu.callfilter.core.PhoneNumber
import io.github.tomiwu.callfilter.core.ScreeningNote
import io.github.tomiwu.callfilter.core.StoredNote
import java.util.concurrent.ConcurrentHashMap

/**
 * Edge: the notes that wait for their call to leave. A note is kept when the engine knows the decision
 * and saved once, when the call is removed: the system call-log row exists then.
 * Logs hold the direction and the decision only: never a number.
 */
internal class PendingNotes(
    private val deps: ScreeningDeps,
) {
    private val unsaved = ConcurrentHashMap<Any, StoredNote>()

    fun keep(
        call: ScreenedCall,
        number: PhoneNumber,
        note: ScreeningNote,
    ) {
        unsaved[call.key] = StoredNote(CallLogKey(number.e164, call.startedAtMs), note)
    }

    /** Saves the note of the call [key]. It does nothing when there is none, so a note is saved once. */
    fun save(key: Any) =
        unsaved.remove(key).ifPresent { stored ->
            deps.notes.save(stored).fold(
                { error -> logWarn("calllog", "note not saved: ${error.javaClass.simpleName}") },
                { logStep("calllog", savedLine(stored)) },
            )
        }
}
