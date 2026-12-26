package com.yagay.ysuite.feature.ydownload

import android.content.Context
import android.content.Intent

/** Keeps legacy/hosted builds working and resolves only this APK's ordinary plugin entry. */
internal fun yDownloadEntryIntent(context: Context): Intent? {
    context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { return it }
    val intent = Intent("com.yagay.ycommon.PLUGIN_ENTRY")
        .setPackage(context.packageName)
        .addCategory(Intent.CATEGORY_DEFAULT)
    val activity = intent.resolveActivity(context.packageManager)?.takeIf {
        it.packageName == context.packageName
    } ?: return null
    return intent.setComponent(activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
