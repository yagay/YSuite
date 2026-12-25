package com.yagay.ysuite.feature.yfiles.provider.document

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.yagay.ysuite.common.Outcome
import com.yagay.ysuite.common.map
import com.yagay.ysuite.feature.yfiles.api.YFileNode
import com.yagay.ysuite.feature.yfiles.api.YFileRef
import com.yagay.ysuite.feature.yfiles.api.YFileType
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-process backend for the managed local-storage surface. It never accepts paths or URIs
 * from a caller, never returns them, and does not take/release storage permissions.
 */
internal class ManagedDocumentBrowser(context: Context, private val approved: (Uri) -> Boolean) {
    private val resolver = context.applicationContext.contentResolver
    private val store = DocumentTreeStore(context.applicationContext)
    private val provider = DocumentFileProvider(resolver, store)
    private val mutex = Mutex()
    private val handles = LinkedHashMap<String, Ref>()

    data class Node(val handle: String, val name: String, val directory: Boolean, val sizeBytes: Long?)
    data class Listing(val nodes: List<Node>, val truncated: Boolean)
    private data class Ref(val tree: Uri, val document: YFileRef, val isTreeRoot: Boolean, val directory: Boolean)

    suspend fun roots(): Listing = mutex.withLock {
        val readable = store.trees().filter { canAccess(it, write = false) }
        val nodes = readable.take(LIMIT).mapNotNull { tree ->
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val ref = YFileRef(DocumentFileProvider.PROVIDER_ID, uri.toString())
            when (val result = provider.stat(ref)) {
                is Outcome.Success -> publish(tree, result.value, root = true)
                is Outcome.Failure -> null
            }
        }
        Listing(nodes, readable.size > LIMIT)
    }

    suspend fun browse(handle: String): Outcome<Listing> = mutex.withLock {
        val ref = resolve(handle)?.takeIf { it.directory } ?: return@withLock denied()
        provider.managedChildren(ref.document, LIMIT + 1).withoutProviderDetails().map { nodes ->
            Listing(nodes.take(LIMIT).mapNotNull { publish(ref.tree, it) }, nodes.size > LIMIT)
        }
    }

    suspend fun stat(handle: String): Outcome<Node> = mutex.withLock {
        val ref = resolve(handle) ?: return@withLock denied()
        provider.stat(ref.document).withoutProviderDetails().map { node ->
            Node(handle, displayName(node.name), node.type == YFileType.Directory, node.sizeBytes)
        }
    }

    suspend fun create(parent: String, name: String, directory: Boolean): Outcome<Node> = mutex.withLock {
        val ref = resolve(parent, write = true)?.takeIf { it.directory } ?: return@withLock denied()
        if (!isManagedDocumentName(name)) return@withLock invalidName()
        val result = if (directory) provider.createDirectory(ref.document, name) else provider.createFile(ref.document, name)
        resultFor(ref.tree, result)
    }

    suspend fun rename(handle: String, name: String): Outcome<Node> = mutex.withLock {
        val ref = resolve(handle, write = true) ?: return@withLock denied()
        if (ref.isTreeRoot) return@withLock denied()
        if (!isManagedDocumentName(name)) return@withLock invalidName()
        val result = provider.rename(ref.document, name)
        // Renaming directories can also invalidate descendant document IDs.
        if (result is Outcome.Success) handles.entries.removeAll { it.value.tree == ref.tree && !it.value.isTreeRoot }
        resultFor(ref.tree, result)
    }

    // Delete is deliberately not exposed until the host confirmation contract exists.

    private fun resolve(handle: String, write: Boolean = false): Ref? =
        handles[handle]?.takeIf { canAccess(it.tree, write) }

    private fun canAccess(tree: Uri, write: Boolean): Boolean {
        if (!ManagedDocumentsContract.isLocalTree(tree) || !approved(tree) || tree !in store.trees()) return false
        return resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && (!write || it.isWritePermission) }
    }

    private fun publish(tree: Uri, node: YFileNode, root: Boolean = false): Node? {
        val uri = Uri.parse(node.ref.path)
        if (node.ref.providerId != DocumentFileProvider.PROVIDER_ID || uri.scheme != "content" ||
            uri.authority != tree.authority || !DocumentsContract.isTreeUri(uri) ||
            DocumentsContract.getTreeDocumentId(uri) != DocumentsContract.getTreeDocumentId(tree)) return null
        val ref = Ref(tree, node.ref, root, node.type == YFileType.Directory)
        val existing = handles.entries.firstOrNull { it.value == ref }?.key
        val handle = existing ?: UUID.randomUUID().toString()
        handles[handle] = ref
        if (handles.size > MAX_HANDLES) handles.remove(handles.keys.first())
        return Node(handle, displayName(node.name), node.type == YFileType.Directory, node.sizeBytes)
    }

    private fun resultFor(tree: Uri, result: Outcome<YFileNode>): Outcome<Node> = when (result) {
        is Outcome.Success -> publish(tree, result.value)?.let { Outcome.Success(it) } ?: denied()
        is Outcome.Failure -> operationFailed()
    }

    private fun <T> Outcome<T>.withoutProviderDetails(): Outcome<T> = when (this) {
        is Outcome.Success -> this
        is Outcome.Failure -> operationFailed()
    }

    private fun displayName(value: String) = value.asSequence()
        .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
        .take(200).joinToString("").ifBlank { "—" }

    private fun denied() = Outcome.Failure("Folder grant or document is unavailable", code = "managed_document_unavailable")
    private fun invalidName() = Outcome.Failure("Invalid document name", code = "managed_document_invalid_name")
    private fun operationFailed() = Outcome.Failure("Document operation failed", code = "managed_document_operation_failed")

    private companion object {
        const val LIMIT = 200
        const val MAX_HANDLES = 1200
    }
}

internal fun isManagedDocumentName(value: String): Boolean =
    value.length in 1..128 && value == value.trim() && value != "." && value != ".." &&
        value.none { it == '/' || it == '\\' || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
