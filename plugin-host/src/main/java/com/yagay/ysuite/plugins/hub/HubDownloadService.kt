package com.yagay.ysuite.plugins.hub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import com.yagay.ysuite.plugins.PluginHostActivity
import com.yagay.ysuite.plugins.R
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

internal object HubApk {
    const val MAX = 512L * 1024 * 1024
    fun dir(context: Context) = File(context.filesDir,"hub-artifacts").apply { mkdirs() }
    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    fun signer(info: PackageInfo): String {
        val cert = info.signingInfo?.apkContentsSigners?.singleOrNull() ?: return ""
        return hex(MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()))
    }
    fun inspect(context: Context, file: File): PackageInfo? =
        context.packageManager.getPackageArchiveInfo(file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES)
    fun verify(context: Context, file: File,target: HubTarget): PackageInfo {
        // Match the active installed signing certificate. A new install needs a separately trusted pin.
        val info = inspect(context,file) ?: throw HubError("apk_invalid")
        val installed = try {
            context.packageManager.getPackageInfo(target.pkg,
                PackageManager.GET_SIGNING_CERTIFICATES)
        } catch (_: PackageManager.NameNotFoundException) { null }
        val expectedSigner = if(installed == null) target.signer else signer(installed)
        if (info.packageName != target.pkg) throw HubError("apk_package")
        if (installed == null && expectedSigner.isBlank()) throw HubError("apk_pin_required")
        if (!HubRules.mayInstall(target.pkg,info.packageName,info.longVersionCode,installed?.longVersionCode ?: 0,
                signer(info),expectedSigner)) throw HubError(if (info.longVersionCode < (installed?.longVersionCode ?: 0L)) "apk_downgrade" else "apk_signer")
        if (info.applicationInfo?.minSdkVersion?.let { it > android.os.Build.VERSION.SDK_INT } == true) throw HubError("apk_android")
        return info
    }
    fun install(context: Context,file: File): Intent {
        val uri = FileProvider.getUriForFile(context,"${context.packageName}.hub.apk",file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    fun bounded(input: InputStream, consume:(ByteArray,Int)->Unit) {
        val buffer = ByteArray(32768)
        var used = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val n = input.read(buffer)
            if (n < 0) break
            used += n
            if (used > MAX) throw HubError("size_limit")
            consume(buffer,n)
        }
    }

    fun extract(context: Context, zip: File, target: HubTarget, dir: File): File {
        var match: File? = null
        var expanded = 0L
        var entries = 0
        ZipInputStream(zip.inputStream().buffered()).use { stream ->
            while (true) {
                val entry = stream.nextEntry ?: break
                if (++entries > 256) throw HubError("archive_entries")
                val candidate = if (!entry.isDirectory && entry.name.endsWith(".apk",true)) File(dir,"candidate-$entries.apk") else null
                // Never use untrusted ZIP paths. Count all inflated bytes, not just APK entries.
                val output = candidate?.outputStream()?.buffered()
                try {
                    bounded(stream) { buffer,n ->
                        expanded += n
                        if (expanded > MAX) throw HubError("size_limit")
                        output?.write(buffer,0,n)
                    }
                } finally { output?.close() }
                if (candidate != null) {
                    val parsed = inspect(context,candidate)
                    // Split APKs and multiple APKs for the same package are not silently installed.
                    if (parsed?.packageName == target.pkg) {
                        if (match != null || parsed.splitNames?.isNotEmpty() == true) throw HubError("apk_ambiguous")
                        match = candidate
                    } else candidate.delete()
                }
            }
        }
        return match ?: throw HubError("apk_package")
    }
}

class HubDownloadService : Service() {
    companion object {
        private const val CHANNEL = "ysuite-project-downloads"
        private const val NOTICE = 921042
        @Volatile internal var active = false
        internal fun start(context: Context,target: HubTarget,build: HubBuild) {
            if (active) throw HubError("download_busy")
            require(build.artifactId != null)
            active = true
            try {
                context.startForegroundService(Intent(context,HubDownloadService::class.java).apply {
                    putExtra("target",target.json().toString())
                    putExtra("id",build.artifactId)
                    putExtra("size",build.bytes)
                    putExtra("digest",build.digest)
                }) ?: throw HubError("download_start")
            } catch (e: Exception) {
                active = false
                throw e
            }
        }
    }
    private val executor = Executors.newSingleThreadExecutor()
    private var running = false
    override fun onBind(intent: Intent?): IBinder? = null
    private fun notice(text: String?, progress: Int?): Notification {
        val open = PendingIntent.getActivity(this,0,Intent(this,PluginHostActivity::class.java).putExtra("hub_diagnostics",true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.hub_download)).setContentText(text ?: getString(R.string.hub_working))
            .setContentIntent(open).setOngoing(progress != null).setAutoCancel(progress == null)
            .setOnlyAlertOnce(true).apply { if (progress != null) setProgress(100,progress,progress<0) }.build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL,getString(R.string.hub_download),NotificationManager.IMPORTANCE_LOW))
        if (running) return START_NOT_STICKY
        startForeground(NOTICE,notice(null,-1),android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        running = true; active = true
        executor.execute {
            val store = HubStore(this)
            val root = HubApk.dir(this)
            val temp = File(root,"work")
            var status = "download_failed"
            try {
                temp.deleteRecursively()
                check(temp.mkdir())
                requireNotNull(intent)
                val target = HubTarget.from(JSONObject(intent.getStringExtra("target") ?: throw HubError("target_missing")))
                val size = intent.getLongExtra("size",0L)
                val id = intent.getLongExtra("id",0L)
                val expectedDigest = intent.getStringExtra("digest").orEmpty()
                if (size > HubApk.MAX) throw HubError("size_limit")
                store.prefs.edit().putString("download_status","downloading").apply()
                val zip = File(temp,"artifact.zip")
                val hash = MessageDigest.getInstance("SHA-256")
                var total = 0L
                var prev = -1
                HubGitHub(store.token()).download(target,id) { input ->
                    zip.outputStream().buffered().use { output ->
                        HubApk.bounded(input) { buffer,n ->
                            output.write(buffer,0,n); hash.update(buffer,0,n); total += n
                            val percent = if(size > 0) (total * 100 / size).toInt().coerceIn(0,99) else -1
                            if (percent >= prev + 5) { manager.notify(NOTICE,notice(null,percent)); prev=percent }
                        }
                    }
                }
                if (expectedDigest.isNotBlank() && expectedDigest != "sha256:" + HubApk.hex(hash.digest())) throw HubError("zip_digest")
                val apk = HubApk.extract(this,zip,target,temp)
                HubApk.verify(this,apk,target)
                val installer=File(root,"installer").apply { mkdirs() }
                val saved = File(installer,"verified-$id-${System.currentTimeMillis()}.apk")
                // Atomic rename on the same volume; old result only replaced after full verification.
                if (!apk.renameTo(saved)) throw HubError("apk_save")
                if (!store.rememberVerified(target,saved)) {
                    saved.delete(); throw HubError("apk_save")
                }
                runCatching { store.trimVerified(saved) }
                status = "download_ready"
                val directory = store.prefs.getString("download_directory",null)
                if (directory != null) {
                    val copied = runCatching {
                        val tree = Uri.parse(directory)
                        val dir = DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
                        val doc = DocumentsContract.createDocument(contentResolver,dir,"application/vnd.android.package-archive",
                            "${target.pkg}-$id.apk") ?: error("create")
                        try {
                            (contentResolver.openOutputStream(doc) ?: error("open")).use { out -> saved.inputStream().use { it.copyTo(out) } }
                        } catch (ex: Exception) {
                            runCatching { DocumentsContract.deleteDocument(contentResolver,doc) }
                            throw ex
                        }
                    }.isSuccess
                    if (!copied) status = "download_ready_export_failed"
                }
            } catch (e: Exception) {
                status = if (e is HubError) e.reason else "download_failed"
            } finally {
                temp.deleteRecursively()
                android.os.Handler(mainLooper).post {
                    running=false; active=false
                    store.prefs.edit().putString("download_status",status).apply()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    manager.notify(NOTICE+1,notice(hubStatus(this,status),null))
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() { executor.shutdownNow(); running=false; active=false; super.onDestroy() }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
}

internal fun hubStatus(context: Context,status: String): String = context.getString(when(status) {
    "download_ready" -> R.string.hub_ready
    "download_ready_export_failed" -> R.string.hub_export_failed
    "downloading" -> R.string.hub_working
    "download_busy" -> R.string.hub_working
    "apk_signer" -> R.string.hub_bad_signer
    "apk_pin_required" -> R.string.hub_pin_required
    "apk_package","apk_ambiguous","apk_invalid" -> R.string.hub_bad_package
    "apk_downgrade" -> R.string.hub_downgrade
    "apk_android" -> R.string.hub_bad_android
    "zip_digest" -> R.string.hub_bad_digest
    else -> R.string.hub_failed
}) + if (status in setOf("download_ready","download_ready_export_failed","downloading")) "" else " ($status)"
