package io.github.tomiwu.callfilter.screening

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import io.github.tomiwu.callfilter.app.dialer.accessibilitySettingsIntent
import io.github.tomiwu.callfilter.app.dialer.isCallAudioServiceEnabled
import io.github.tomiwu.callfilter.core.requiredPermissions

/**
 * Edge: the first-run help screen. It shows the setup steps of docs/SMOKE_TEST.md (sections 3, 3a and 4)
 * with a status and a button for each step. It has no branch: the pure helpers in SetupScreen.kt decide.
 */
class ScreeningSetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_screening_setup)
        onClick(R.id.setup_permissions_button) { requestPermissions(permissionNames().toTypedArray(), REQUEST_CODE) }
        onClick(R.id.setup_app_settings_button) { startActivity(appSettingsIntent(this)) }
        onClick(R.id.setup_listening_button) { startActivity(accessibilitySettingsIntent()) }
        onClick(R.id.setup_dialer_button) { startActivity(dialerRoleRequestIntent(this)) }
        onClick(R.id.setup_done_button) { finish() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    private fun render() {
        show(R.id.setup_permissions_status, R.id.setup_permissions_button, permissionsStep())
        show(R.id.setup_listening_status, R.id.setup_listening_button, listeningStep())
        show(R.id.setup_dialer_status, R.id.setup_dialer_button, dialerStep())
    }

    private fun permissionsStep(): StepView =
        stepView(
            allGranted(permissionNames()) { name -> isGranted(checkSelfPermission(name)) },
            R.string.setup_permissions_ok,
            R.string.setup_permissions_missing,
        )

    private fun listeningStep(): StepView =
        stepView(isCallAudioServiceEnabled(), R.string.setup_listening_on, R.string.setup_listening_off)

    private fun dialerStep(): StepView =
        stepView(dialerRoleHeld(this), R.string.setup_dialer_ok, R.string.setup_dialer_missing)

    private fun show(
        statusId: Int,
        buttonId: Int,
        step: StepView,
    ) {
        findViewById<TextView>(statusId).setText(step.statusRes)
        findViewById<View>(buttonId).visibility = visibilityOf(step.showButton)
    }

    private fun onClick(
        id: Int,
        action: () -> Unit,
    ) = findViewById<View>(id).setOnClickListener { action() }

    private fun permissionNames(): List<String> = requiredPermissions(Build.VERSION.SDK_INT)

    private companion object {
        const val REQUEST_CODE = 1
    }
}
