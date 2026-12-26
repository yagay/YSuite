package com.yagay.suite.core

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object SuiteLog {
    private val lock = Any()

    fun i(context: Context, module: String, message: String) = write(context, module, "I", message, null)
    fun e(context: Context, module: String, message: String, error: Throwable? = null) = write(context, module, "E", message, error)

    fun write(context: Context, module: String, level: String, message: String, error: Throwable? = null) {
        val safeModule = module.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_.-]"), "_")
        val settingScope = safeModule.takeIf { it.matches(Regex("[a-z][a-z0-9_-]{0,63}")) }
        val options = SuiteCommonSettings(context).logging(settingScope)
        if (!options.accepts(level)) return
        val dir = File(context.filesDir, "suite-logs/$safeModule").apply { mkdirs() }
        val current = File(dir, "current.log")
        synchronized(lock) {
            if (current.length() >= options.maxFileBytes) {
                val previous = File(dir, "previous.log")
                if (previous.exists()) previous.delete()
                if (options.keepPrevious) current.renameTo(previous)
                else current.delete()
            }
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            current.appendText(buildString {
                append(timestamp).append(' ').append(level).append(' ')
                append('[').append(safeModule).append("] ").append(message).append('\n')
                if (error != null) append(error.stackTraceToString()).append('\n')
            })
        }
    }

    /**
     * Export a real diagnostic package, not just files that individual features happened to log.
     * Every package includes a fresh _diagnostics snapshot. A single-feature export includes the
     * same common foundation plus that feature's module-specific evidence.
     */
    @JvmOverloads
    fun export(context: Context, modules: Set<String>? = null, sdkDiagnostics: String? = null): String {
        val app = context.applicationContext
        val root = File(app.filesDir, "suite-logs").apply { mkdirs() }

        if (modules == null || "ydiag" in modules) prepareYDiagForExport()
        SuiteDiagnostics.collect(app, modules)

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val label = when {
            modules == null -> "all"
            modules.size == 1 -> modules.first()
            else -> "selected"
        }
        val fileName = "YSuite-$label-diagnostic-$stamp.zip"
        val relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/${SuiteContract.LOG_EXPORT_SUBDIR}"
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Unable to create Download/${SuiteContract.LOG_EXPORT_SUBDIR}/$fileName")

        try {
            resolver.openOutputStream(uri, "w")?.buffered()?.use { output ->
                ZipOutputStream(output).use { zip ->
                    if (sdkDiagnostics != null) {
                        zip.putNextEntry(ZipEntry("common-sdk/state.txt"))
                        zip.write(sdkDiagnostics.take(32768).toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }
                    val alwaysInclude = setOf(
                        "_diagnostics",
                        SuiteContract.HOST_MODULE_ID,
                        SuiteContract.CRASH_MODULE_ID,
                    )
                    root.listFiles()?.filter { it.isDirectory }?.forEach { moduleDir ->
                        val include = moduleDir.name in alwaysInclude ||
                            modules == null || moduleDir.name in modules
                        if (!include) return@forEach
                        moduleDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                            addFile(zip, file, "${moduleDir.name}/${file.name}")
                        }
                    }

                    if (modules == null || "yfloat" in modules) {
                        listOf(
                            File(app.filesDir, "yfloat-fl-diagnostic.log"),
                            File(app.filesDir, "yfloat-fl-diagnostic.log.old")
                        ).filter { it.isFile }.forEach { file ->
                            addFile(zip, file, "yfloat/${file.name}")
                        }
                    }

                    if (modules == null || "ydiag" in modules) {
                        newestYDiagSession(app)?.let { session ->
                            addTree(zip, session, "ydiag/latest-session")
                        }
                    }
                }
            } ?: error("Unable to open Download/${SuiteContract.LOG_EXPORT_SUBDIR}/$fileName")

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }

        return "Download/${SuiteContract.LOG_EXPORT_SUBDIR}/$fileName"
    }

    private fun prepareYDiagForExport() {
        runCatching {
            val serviceClass = Class.forName("com.yagay.ydiag.service.MonitorService")
            val companion = serviceClass.getField("Companion").get(null)
            companion.javaClass.getMethod("prepareForExport").invoke(companion)
        }
    }

    private fun newestYDiagSession(context: Context): File? =
        File(context.filesDir, "sessions")
            .listFiles()
            .orEmpty()
            .filter { it.isDirectory }
            .maxByOrNull { it.lastModified() }

    private fun addTree(zip: ZipOutputStream, root: File, prefix: String) {
        root.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(root).invariantSeparatorsPath
            addFile(zip, file, "$prefix/$relative")
        }
    }

    private fun addFile(zip: ZipOutputStream, file: File, entryName: String) {
        zip.putNextEntry(ZipEntry(entryName))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }
}
