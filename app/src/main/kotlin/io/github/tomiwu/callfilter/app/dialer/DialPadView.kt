package io.github.tomiwu.callfilter.app.dialer

import android.content.Context
import android.content.Intent
import android.text.Editable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.core.DIAL_PAD_ROWS

/** Edge: fills [keys] with one row of buttons for each row of the dial pad. [onKey] gets the label of a tapped key. */
fun addDialKeys(
    context: Context,
    keys: ViewGroup,
    onKey: (String) -> Unit,
) {
    DIAL_PAD_ROWS.forEach { labels ->
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEach { label -> row.addView(keyButton(context, row, label, onKey)) }
        keys.addView(row)
    }
}

private fun keyButton(
    context: Context,
    row: ViewGroup,
    label: String,
    onKey: (String) -> Unit,
): Button =
    (LayoutInflater.from(context).inflate(R.layout.dial_key, row, false) as Button).apply {
        text = label
        setOnClickListener { onKey(label) }
    }

/** Removes the last character, if there is one. */
fun Editable.deleteLastChar() {
    if (isNotEmpty()) delete(length - 1, length)
}

/** The number of a tel: request, or an empty text for any other request. */
fun Intent.telNumber(): String =
    data
        ?.takeIf { uri -> uri.scheme == "tel" }
        ?.schemeSpecificPart
        .orEmpty()
