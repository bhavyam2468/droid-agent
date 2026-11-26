package dev.droidagent.core

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** Which system permissions and roles the assistant currently holds. */
object AssistantRole {

    fun isDefaultAssistant(context: Context): Boolean =
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true

    fun hasMicrophone(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun hasApiKey(): Boolean = dev.droidagent.core.live.LiveConfig.apiKey.isNotBlank()

    /** The assistant role can't be requested with a dialog; the system picker is the only way. */
    fun defaultAssistantPicker(context: Context): Intent {
        val voiceInput = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
        val target = if (voiceInput.resolveActivity(context.packageManager) != null) voiceInput
        else Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        return target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
