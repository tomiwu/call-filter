package io.github.tomiwu.callfilter.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import io.github.tomiwu.callfilter.R
import io.github.tomiwu.callfilter.app.dialer.addDialKeys
import io.github.tomiwu.callfilter.app.dialer.deleteLastChar
import io.github.tomiwu.callfilter.app.dialer.pickedPhoneNumber
import io.github.tomiwu.callfilter.app.dialer.placeOutgoingCall
import io.github.tomiwu.callfilter.app.dialer.telNumber
import io.github.tomiwu.callfilter.core.DialString
import io.github.tomiwu.callfilter.core.catching
import io.github.tomiwu.callfilter.core.normalizeDialNumber

/**
 * Edge: the dial pad. It opens from the launcher and from ACTION_DIAL with a tel: number.
 * Call places the call with Telecom. The in-call screen then shows the ongoing call.
 * Settings opens [MainActivity].
 */
class DialerActivity : Activity() {
    private val number: EditText by lazy { findViewById(R.id.dial_number) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dialer)
        number.showSoftInputOnFocus = false
        addDialKeys(this, findViewById(R.id.dial_keys)) { label -> number.append(label) }
        findViewById<Button>(R.id.dial_delete_button).apply {
            setOnClickListener { number.text.deleteLastChar() }
            setOnLongClickListener {
                number.text.clear()
                true
            }
        }
        findViewById<Button>(R.id.dial_call_button).setOnClickListener { placeCall() }
        findViewById<Button>(R.id.dial_contact_button).setOnClickListener { openContactPicker() }
        findViewById<Button>(R.id.dial_settings_button).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        showTelNumber(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showTelNumber(intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CALL_PHONE) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                placeCall()
            } else {
                showStatus(R.string.dial_permission_denied)
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CONTACT && resultCode == RESULT_OK) {
            data?.data?.let { uri -> setNumber(pickedPhoneNumber(this, uri)) }
        }
    }

    private fun setNumber(text: String) {
        number.setText(text)
        number.setSelection(number.text.length)
    }

    /** ACTION_DIAL with a tel: number fills the field. The user still taps Call. */
    private fun showTelNumber(request: Intent) {
        request.telNumber().let { typed -> if (typed.isNotEmpty()) setNumber(typed) }
    }

    private fun placeCall() {
        showStatus(R.string.dial_status_empty)
        normalizeDialNumber(number.text.toString()).fold(
            { showStatus(R.string.dial_invalid_number) },
            { dial -> placeWithPermission(dial) },
        )
    }

    private fun placeWithPermission(dial: DialString) {
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            placeOutgoingCall(this, dial).onLeft { showStatus(R.string.dial_failed) }
        } else {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQUEST_CALL_PHONE)
        }
    }

    @Suppress("DEPRECATION")
    private fun openContactPicker() {
        catching("contact picker") {
            startActivityForResult(
                Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI),
                REQUEST_CONTACT,
            )
        }.onLeft { showStatus(R.string.dial_contact_failed) }
    }

    private fun showStatus(message: Int) {
        findViewById<TextView>(R.id.dial_status).setText(message)
    }

    private companion object {
        const val REQUEST_CALL_PHONE = 1
        const val REQUEST_CONTACT = 2
    }
}
