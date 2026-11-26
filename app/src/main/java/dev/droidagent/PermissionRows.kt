package dev.droidagent

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import dev.droidagent.core.AssistantRole
import dev.droidagent.ui.Card
import dev.droidagent.ui.Tokens

/**
 * The three things the assistant needs, as rows that fix themselves when tapped.
 * Shared by first-run setup and Settings › Permissions so they always agree.
 */
class PermissionRows(private val activity: Activity, private val tokens: Tokens) {
    private lateinit var assistant: TextView
    private lateinit var microphone: TextView
    private lateinit var key: TextView
    private var askedForMic = false

    val missing: Int
        get() = listOf(
            AssistantRole.isDefaultAssistant(activity),
            AssistantRole.hasMicrophone(activity),
            AssistantRole.hasApiKey(),
        ).count { !it }

    fun addTo(card: LinearLayout) {
        microphone = Card.row(card, tokens, activity.getString(R.string.row_microphone)) { requestMicrophone() }
        Card.divider(card, tokens)
        assistant = Card.row(card, tokens, activity.getString(R.string.row_assistant)) {
            activity.startActivity(AssistantRole.defaultAssistantPicker(activity))
        }
        Card.divider(card, tokens)
        key = Card.row(card, tokens, activity.getString(R.string.row_api_key), onClick = null)
    }

    /** Re-read everything; call from onResume and after permission results. */
    fun render() {
        microphone.status(AssistantRole.hasMicrophone(activity), R.string.value_allowed, R.string.value_allow)
        assistant.status(AssistantRole.isDefaultAssistant(activity), R.string.value_active, R.string.value_set)
        key.status(AssistantRole.hasApiKey(), R.string.value_found, R.string.value_missing)
    }

    private fun requestMicrophone() {
        when {
            AssistantRole.hasMicrophone(activity) -> Unit
            activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) || !askedForMic -> {
                askedForMic = true
                activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            }
            // Denied for good: only the system app-info screen can grant it now.
            else -> activity.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
            )
        }
    }

    private fun TextView.status(ok: Boolean, okText: Int, actionText: Int) {
        text = activity.getString(if (ok) okText else actionText)
        setTextColor(if (ok) tokens.muted else tokens.attention)
    }

    companion object {
        const val REQUEST_MIC = 1
    }
}
