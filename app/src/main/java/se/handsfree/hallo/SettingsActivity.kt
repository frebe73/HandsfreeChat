package se.handsfree.hallo

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Switch

/** Väljer vilken app du pratar med och vad som läses upp. Vilken Signal-chatt som används väljs på startsidan. */
class SettingsActivity : Activity() {
    private lateinit var groupOnly: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = Ui(this)
        val page = ui.page(R.string.settings_button)

        val target = ui.card(page, R.string.settings_target)
        ui.choice(target, Target.entries.map { it.label }, Target.current(this).ordinal) { Target.select(this, Target.entries[it]) }
        ui.hint(target, R.string.target_hint)

        val reading = ui.card(page, R.string.settings_reading)
        ui.toggle(reading, MessageReader.isEnabled(this)) { on ->
            MessageReader.setEnabled(this, on)
            groupOnly.isEnabled = on
        }.setText(R.string.read_messages)
        groupOnly = ui.toggle(reading, MessageReader.isGroupOnly(this)) { MessageReader.setGroupOnly(this, it) }
        groupOnly.isEnabled = MessageReader.isEnabled(this)

        val lock = ui.card(page, R.string.settings_lock)
        ui.row(lock, R.string.extend_unlock, R.string.extend_unlock_hint) { openExtendUnlock() }

        val more = ui.card(page, R.string.settings_more)
        ui.row(more, R.string.setup_page_button, R.string.setup_page_hint) {
            startActivity(Intent(this, MainActivity::class.java))
        }
        ui.row(more, R.string.clear_history, R.string.clear_history_hint) {
            AlertDialog.Builder(this)
                .setMessage(R.string.clear_history_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear) { _, _ -> History.get(this).clear() }
                .show()
        }
    }

    /** Android låter inte appar öppna Håll olåst direkt, så öppna sidan där det finns. */
    private fun openExtendUnlock() {
        for (action in listOf("com.android.settings.MORE_SECURITY_PRIVACY_SETTINGS", Settings.ACTION_SECURITY_SETTINGS)) {
            try {
                startActivity(Intent(action))
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }

    override fun onResume() {
        super.onResume()
        groupOnly.text = getString(
            R.string.read_group_only, SignalGroup.current(this)?.name ?: getString(R.string.chosen_chat),
        )
    }
}
