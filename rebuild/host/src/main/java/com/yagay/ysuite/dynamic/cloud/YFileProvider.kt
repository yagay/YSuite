package com.yagay.ysuite.dynamic.cloud


interface YFileProvider {
    val descriptor: YFileProviderDescriptor

    fun root(): YFileRef

    fun parent(ref: YFileRef): YFileRef?

    suspend fun list(
        directory: YFileRef,
        query: YFileQuery = YFileQuery(),
    ): Result<List<YFileNode>>

    suspend fun stat(
        ref: YFileRef,
    ): Result<YFileNode>

    suspend fun createDirectory(
        parent: YFileRef,
        name: String,
    ): Result<YFileNode>

    suspend fun createFile(
        parent: YFileRef,
        name: String,
    ): Result<YFileNode>

    suspend fun rename(
        ref: YFileRef,
        newName: String,
    ): Result<YFileNode>

    suspend fun delete(
        ref: YFileRef,
    ): Result<Unit>

    suspend fun copy(
        source: YFileRef,
        destinationDirectory: YFileRef,
        targetName: String,
        replace: Boolean,
    ): Result<YFileNode>

    suspend fun move(
        source: YFileRef,
        destinationDirectory: YFileRef,
        targetName: String,
        replace: Boolean,
    ): Result<YFileNode>

    suspend fun read(
        ref: YFileRef,
        offset: Long,
        maxBytes: Int,
    ): Result<YFileChunk>

    suspend fun write(
        ref: YFileRef,
        offset: Long,
        data: ByteArray,
        truncate: Boolean = false,
    ): Result<Unit>

    suspend fun setPosixMode(
        ref: YFileRef,
        mode: Int,
    ): Result<Unit> =
        unsupported("posix_mode")

    suspend fun createSymbolicLink(
        parent: YFileRef,
        name: String,
        target: String,
    ): Result<YFileNode> =
        unsupported("symbolic_link")

    suspend fun readSymbolicLink(
        ref: YFileRef,
    ): Result<String> =
        unsupported("read_symbolic_link")

    private fun <T> unsupported(
        capability: String,
    ): Result<T> =
        Result.failure(UnsupportedOperationException(capability))
}


interface YFileProviderCatalog {
    val descriptors: List<YFileProviderDescriptor>

    fun descriptor(
        providerId: String,
    ): Result<YFileProviderDescriptor>

    fun capabilityMatrix(
        providerId: String,
    ): Result<YFileProviderCapabilityMatrix>
}
