package com.andreabozzali.scrollbreak

import android.content.Context
import android.content.pm.PackageManager

object Instagram {

    const val PACKAGE = "com.instagram.android"

    /**
     * Versione di Instagram installata, o null se l'app non è installata.
     * Richiede la dichiarazione <queries> nel manifest (da Android 11 le app
     * non si vedono a vicenda senza).
     */
    fun installedVersion(context: Context): String? = try {
        context.packageManager.getPackageInfo(PACKAGE, 0).versionName
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
