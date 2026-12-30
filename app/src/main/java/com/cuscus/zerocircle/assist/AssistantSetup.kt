package com.cuscus.zerocircle.assist

import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.cuscus.zerocircle.data.ScreenAccess

/** What the user still has to do before ZeroCircle works. */
enum class SetupStatus { UNSUPPORTED, NEEDS_ASSISTANT, NEEDS_SCREEN_ACCESS, NOT_TRIED, READY }

/** @param access what the system allowed last time, or null if never tried. */
fun setupStatus(
    isSupported: Boolean,
    isAssistant: Boolean,
    access: ScreenAccess?
): SetupStatus = when {
    !isSupported -> SetupStatus.UNSUPPORTED
    !isAssistant -> SetupStatus.NEEDS_ASSISTANT
    access == null -> SetupStatus.NOT_TRIED
    !access.isComplete -> SetupStatus.NEEDS_SCREEN_ACCESS
    else -> SetupStatus.READY
}

/** Android does not offer assistants in work profiles and on low memory devices. */
fun isAssistantSupported(context: Context): Boolean =
    context.getSystemService(RoleManager::class.java).isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
        !context.getSystemService(ActivityManager::class.java).isLowRamDevice

fun isDefaultAssistant(context: Context): Boolean =
    context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)

/**
 * Android has no dialog to request this role: the user must choose it in settings.
 *
 * @param flags how to open them. Outside of a page, a new task is needed.
 */
fun openAssistantSettings(context: Context, flags: Int = 0) {
    val actions = listOf(
        Settings.ACTION_VOICE_INPUT_SETTINGS,
        Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
        Settings.ACTION_SETTINGS
    )
    for (action in actions) {
        try {
            context.startActivity(Intent(action).addFlags(flags))
            return
        } catch (_: ActivityNotFoundException) {
            // Not every system has every screen: try the next, more general one.
        }
    }
}
