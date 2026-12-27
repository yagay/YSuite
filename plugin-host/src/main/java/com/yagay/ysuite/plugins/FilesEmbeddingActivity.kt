package com.yagay.ysuite.plugins

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.window.embedding.EmbeddingAspectRatio
import androidx.window.embedding.RuleController
import androidx.window.embedding.SplitAttributes
import androidx.window.embedding.SplitController
import androidx.window.embedding.SplitPairFilter
import androidx.window.embedding.SplitPairRule
import java.security.MessageDigest

/** A private anchor keeps the plugin on Suite's task and owns the Activity Result. */
class FilesEmbeddingActivity : Activity() {
    private var rule: SplitPairRule? = null
    private lateinit var notice: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!BuildConfig.FILES_EMBEDDING_TRIAL) { finish(); return }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val back = Button(this).apply {
            setText(android.R.string.cancel)
            setOnClickListener { finish() }
        }
        notice = TextView(this)
        content.addView(back)
        content.addView(notice)
        setContentView(content)
        if (state == null) {
            content.post { if (!isFinishing && !isDestroyed) launchEmbeddedFiles() }
        }
    }

    @Suppress("DEPRECATION")
    private fun launchEmbeddedFiles() {
        if (Build.VERSION.SDK_INT < 33 ||
            SplitController.getInstance(this).splitSupportStatus != SplitController.SplitSupportStatus.SPLIT_AVAILABLE) {
            unavailable()
            return
        }
        val target = ComponentName(PLUGIN, ENTRY)
        try {
            val info = packageManager.getActivityInfo(target, 0)
            val currentSigners = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners.orEmpty()
            if (!info.exported || !info.enabled || !info.applicationInfo.enabled ||
                packageManager.checkSignatures(packageName, PLUGIN) != PackageManager.SIGNATURE_MATCH ||
                currentSigners.size != 1 || info.knownActivityEmbeddingCerts.none { cert ->
                    val digest = MessageDigest.getInstance("SHA-256").digest(currentSigners.single().toByteArray())
                    cert.equals(digest.joinToString("") { "%02x".format(it.toInt() and 255) }, ignoreCase = true)
                }) {
                unavailable()
                return
            }
            val attrs = SplitAttributes.Builder()
                .setSplitType(SplitAttributes.SplitType.ratio(0.18f))
                .setLayoutDirection(SplitAttributes.LayoutDirection.TOP_TO_BOTTOM)
                .build()
            val pair = SplitPairRule.Builder(setOf(SplitPairFilter(componentName, target, null)))
                .setMinWidthDp(300).setMinSmallestWidthDp(300).setMinHeightDp(380)
                .setMaxAspectRatioInPortrait(EmbeddingAspectRatio.ALWAYS_ALLOW)
                .setDefaultSplitAttributes(attrs)
                .build()
            RuleController.getInstance(this).addRule(pair)
            rule = pair
            startActivityForResult(Intent().setComponent(target), OPEN_FILES)
        } catch (_: Exception) {
            unavailable()
        }
    }

    @Deprecated("Framework result is needed for cross-UID caller identity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != OPEN_FILES) return
        if (resultCode == RESULT_OK) finish() else unavailable()
    }

    private fun unavailable() {
        notice.setText(R.string.files_embedding_unavailable)
    }

    override fun onDestroy() {
        if (isFinishing) rule?.let { RuleController.getInstance(this).removeRule(it) }
        super.onDestroy()
    }

    private companion object {
        const val OPEN_FILES = 805
        const val PLUGIN = "com.yagay.yfiles.embeddingtest"
        const val ENTRY = "com.yagay.yfiles.EmbeddedFilesActivity"
    }
}
