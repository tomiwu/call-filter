// SPDX-License-Identifier: GPL-3.0-only
package org.fossify.phone.dialogs

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder

/**
 * Issue #67: the details of the screening note of one call (category, outcome, who, about, parcel, call back,
 * when the app listened). The lines come from `ScreeningNotes.detailFor`. A call with no note shows nothing.
 */
class NoteDetailDialog(activity: BaseSimpleActivity, lines: List<String>) {
    init {
        if (lines.isNotEmpty()) {
            activity.getAlertDialogBuilder()
                .setMessage(lines.joinToString("\n"))
                .setPositiveButton(org.fossify.commons.R.string.ok, null)
                .show()
        }
    }
}
