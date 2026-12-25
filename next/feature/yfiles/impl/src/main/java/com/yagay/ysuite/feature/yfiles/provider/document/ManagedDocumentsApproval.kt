package com.yagay.ysuite.feature.yfiles.provider.document

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager

/** Only handles the one-time grant and Android's own folder picker; never opens YFiles UI. */
class ManagedDocumentsApproval : Activity() {
    private fun allowed() = packageName == ManagedDocumentsContract.PLUGIN &&
        callingPackage == ManagedDocumentsContract.HOST &&
        callingActivity?.packageName == ManagedDocumentsContract.HOST

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setResult(RESULT_CANCELED)
        if (!allowed()) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (intent.action == PICK) {
            if (state == null) {
                runCatching {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(ManagedDocumentsContract.ACCESS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), SELECT)
                }.onFailure { finish() }
            }
            return
        }
        if (intent.action != GRANT) { finish(); return }
        val zh = resources.configuration.locales[0].language == "zh"
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (zh) "允许 YSuite 管理所选文件夹？" else "Let YSuite manage selected folders?")
            .setMessage(if (zh) "只限随后用 Android 选择器添加的本地文件夹。YSuite 可以查看、新建和重命名其中的条目。"
                else "Only local folders you add through Android’s picker. YSuite can list, create and rename entries there.")
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (allowed()) setResult(RESULT_OK, Intent().setData(ManagedDocumentsContract.uri)
                    .addFlags(ManagedDocumentsContract.ACCESS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
                finish()
            }.setOnCancelListener { finish() }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnTouchListener { _, event -> event.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED != 0 }
        }
    }

    @Deprecated("Android picker result carries the URI permission")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SELECT) return
        val uri = data?.data
        if (allowed() && intent.action == PICK && resultCode == RESULT_OK && uri != null &&
            ManagedDocumentsContract.remember(this, uri, data.flags)) {
            setResult(RESULT_OK)
        }
        finish()
    }

    private companion object {
        const val GRANT = "com.yagay.yfiles.action.GRANT_MANAGED_DOCUMENTS"
        const val PICK = "com.yagay.yfiles.action.PICK_MANAGED_DOCUMENT_TREE"
        const val SELECT = 884
    }
}
