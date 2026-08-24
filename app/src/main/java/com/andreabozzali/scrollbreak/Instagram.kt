package com.andreabozzali.scrollbreak

import android.content.Context
import android.content.pm.PackageManager

object Instagram {

    const val PACKAGE = "com.instagram.android"

    /**
     * The installed Instagram version, or null if the app is not installed.
     * Requires the <queries> declaration in the manifest — since Android 11
     * apps cannot see each other without it.
     */
    fun installedVersion(context: Context): String? = try {
        context.packageManager.getPackageInfo(PACKAGE, 0).versionName
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
