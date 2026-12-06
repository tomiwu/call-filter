package io.github.tomiwu.callfilter.app

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import io.github.tomiwu.callfilter.R

/** Edge: the start screen. Later issues add the default dialer request and the settings. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { setText(R.string.status_not_ready) })
    }
}
