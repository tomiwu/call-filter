package io.github.tomiwu.callfilter.screening

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import io.github.tomiwu.callfilter.core.PassEvent
import java.util.concurrent.ConcurrentHashMap

/**
 * Edge: the ring screen of a passed call. The full-screen intent of the call notification opens it, also on the
 * lock screen. It shows the note and two buttons. It has no branch of its own. It closes when the ring ends
 * ([closeAll]); the answer opens the in-call screen of the host app.
 */
class PassRingingActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        open.add(this)
        setContentView(R.layout.activity_pass_ringing)
        findViewById<TextView>(R.id.ring_note).setText(intent.getStringExtra(EXTRA_NOTE))
        findViewById<TextView>(R.id.ring_answer).setOnClickListener { PassRegistry.dispatch(PassEvent.UserAnswered) }
        findViewById<TextView>(R.id.ring_decline).setOnClickListener { PassRegistry.dispatch(PassEvent.UserDeclined) }
    }

    override fun onDestroy() {
        open.remove(this)
        super.onDestroy()
    }

    internal companion object {
        const val EXTRA_NOTE = "io.github.tomiwu.callfilter.RING_NOTE"
        private val open: MutableSet<Activity> = ConcurrentHashMap.newKeySet()

        /** Closes every ring screen. The ring ended, so the screen has no use. */
        fun closeAll() = open.forEach(Activity::finish)
    }
}
