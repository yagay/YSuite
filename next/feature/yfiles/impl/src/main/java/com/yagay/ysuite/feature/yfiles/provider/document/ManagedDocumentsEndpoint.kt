package com.yagay.ysuite.feature.yfiles.provider.document

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.provider.DocumentsContract
import com.yagay.ysuite.common.Outcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

internal object ManagedDocumentsContract {
    const val HOST = "com.yagay.YSuite.plugins"
    const val PLUGIN = "com.yagay.yfiles"
    const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val uri: Uri = Uri.parse("content://com.yagay.yfiles.ysuite.documents-v1/selected")
    private const val PREFS = "ysuite_user_selected_doc_trees"
    private const val KEY = "approved"
    fun isLocalTree(uri: Uri): Boolean = uri.scheme == "content" && DocumentsContract.isTreeUri(uri) &&
        uri.authority in setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents",
            "com.android.providers.media.documents")
    fun selected(context: Context, uri: Uri): Boolean =
        uri.toString() in context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet()).orEmpty()
    @Synchronized fun remember(context: Context, uri: Uri, flags: Int): Boolean {
        if (!isLocalTree(uri) || flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) return false
        if (!DocumentTreeStore(context).add(uri, flags)) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val selected = prefs.getStringSet(KEY, emptySet()).orEmpty().toMutableSet().apply { add(uri.toString()) }
        return prefs.edit().putStringSet(KEY, selected).commit()
    }
}

/** Exact Android URI grant and caller identity are both required before touching plugin data. */
class ManagedDocumentsEndpoint : ContentProvider() {
    private val browser by lazy {
        val owner = requireNotNull(context)
        ManagedDocumentBrowser(owner) { ManagedDocumentsContract.selected(owner, it) }
    }
    override fun onCreate() = true
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        requireAccess(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        require(projection == null && selection == null && sortOrder == null)
        val handle = selectionArgs?.singleOrNull()
        require(selectionArgs == null || handle != null && HANDLE.matches(handle))
        val listing = runBlocking(Dispatchers.IO) {
            if (handle == null) browser.roots() else when (val result = browser.browse(handle)) {
                is Outcome.Success -> result.value
                is Outcome.Failure -> throw IllegalStateException("Directory unavailable")
            }
        }
        requireAccess(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return MatrixCursor(arrayOf("handle", "name", "directory", "size_bytes")).apply {
            extras = Bundle().apply { putBoolean("truncated", listing.truncated) }
            listing.nodes.forEach { node ->
                addRow(arrayOf(node.handle, node.name, if (node.directory) 1 else 0, node.sizeBytes))
            }
        }
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        requireAccess(uri, ManagedDocumentsContract.ACCESS)
        require(selection == null && selectionArgs == null && values != null &&
            values.keySet() == setOf("operation", "handle", "name"))
        val op = values.get("operation") as? String ?: return 0
        val handle = (values.get("handle") as? String)?.takeIf(HANDLE::matches) ?: return 0
        val name = (values.get("name") as? String)?.takeIf(::isManagedDocumentName) ?: return 0
        val result = runBlocking(Dispatchers.IO) {
            when (op) {
                "create_directory" -> browser.create(handle, name, true)
                "create_file" -> browser.create(handle, name, false)
                "rename" -> browser.rename(handle, name)
                else -> return@runBlocking null
            }
        }
        return if (result is Outcome.Success) 1 else 0
    }

    private fun requireAccess(uri: Uri, modes: Int) {
        val owner = requireNotNull(context)
        if (owner.packageName != ManagedDocumentsContract.PLUGIN || uri != ManagedDocumentsContract.uri ||
            callingPackage != ManagedDocumentsContract.HOST ||
            owner.checkUriPermission(uri, Binder.getCallingPid(), Binder.getCallingUid(), modes) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Managed document access is not granted")
        }
    }

    private companion object {
        val HANDLE = Regex("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")
    }
}
