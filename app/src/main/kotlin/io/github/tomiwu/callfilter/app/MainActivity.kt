package io.github.tomiwu.callfilter.app

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.app.dialer.defaultDialerRoleRequestIntent
import io.github.tomiwu.callfilter.app.dialer.isDefaultDialerRoleHeld
import io.github.tomiwu.callfilter.core.DialerReadiness
import io.github.tomiwu.callfilter.core.dialerReadiness

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<Button>(R.id.request_default_dialer).setOnClickListener {
            defaultDialerRoleRequestIntent()?.let { startActivity(it) }
        }
        renderDialerStatus()
    }

    override fun onResume() {
        super.onResume()
        renderDialerStatus()
    }

    private fun renderDialerStatus() {
        val readiness = dialerReadiness(isDefaultDialerRoleHeld())
        findViewById<TextView>(R.id.dialer_status).setText(
            when (readiness) {
                DialerReadiness.Ready -> R.string.status_ready
                DialerReadiness.NotDefaultDialer -> R.string.status_not_ready
            },
        )
        findViewById<Button>(R.id.request_default_dialer).apply {
            val notReady = readiness is DialerReadiness.NotDefaultDialer
            visibility = if (notReady) View.VISIBLE else View.GONE
            isEnabled = notReady && defaultDialerRoleRequestIntent() != null
        }
    }
}
