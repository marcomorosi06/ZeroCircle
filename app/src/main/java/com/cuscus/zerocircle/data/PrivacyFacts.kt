package com.cuscus.zerocircle.data

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Facts read from the installed app, not hard-coded claims. */
data class PrivacyFacts(
    val hasInternet: Boolean,
    val allowsBackup: Boolean,
    val versionName: String
) {
    companion object {
        fun read(context: Context): PrivacyFacts {
            val info = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
            )
            return PrivacyFacts(
                hasInternet = info.requestedPermissions.orEmpty().contains(Manifest.permission.INTERNET),
                allowsBackup =
                    context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0,
                versionName = info.versionName.orEmpty()
            )
        }
    }
}
