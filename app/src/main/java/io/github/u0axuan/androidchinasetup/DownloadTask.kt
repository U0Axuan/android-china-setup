package io.github.u0axuan.androidchinasetup

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import java.io.File

/** A single foreground-initiated download is shared by all activity instances. */
internal object DownloadTask {
    private val main = Handler(Looper.getMainLooper())
    var downloadBusy by mutableStateOf(false)
        private set
    var downloadPercent by mutableIntStateOf(0)
        private set
    var downloadText by mutableStateOf("")
    var updateDownload by mutableStateOf(false)
        private set

    var paused by mutableStateOf(false)
        private set
    var cancelled by mutableStateOf(false)
        private set
    private var control: TransferControl? = null

    fun togglePause() {
        if (!downloadBusy || cancelled) return
        paused = !paused
        control?.pause(paused)
    }

    fun clearCancellation() { if (!downloadBusy) cancelled = false }

    fun cancel() {
        if (!downloadBusy || cancelled) return
        cancelled = true
        paused = false
        control?.cancel()
    }

    var activeRepository by mutableStateOf("")
        private set
    data class Pending(val file: File, val packageId: String, val code: Long)
    val pending = mutableStateMapOf<String, Pending>()
    val messages = mutableStateMapOf<String, String>()

    private fun records(context: Context) = context.getSharedPreferences("pending-installs", Context.MODE_PRIVATE)
    private fun savedApk(context: Context, repo: String) =
        File(File(context.cacheDir, "apk_downloads"), repo.replace("/", "@") + ".apk")

    fun restore(context: Context) {
        for ((repo, record) in records(context).all) {
            val file = savedApk(context, repo)
            val fields = (record as? String)?.split('|')
            val code = fields?.getOrNull(1)?.toLongOrNull()
            if (fields != null && code != null && file.isFile && file.length() == fields.getOrNull(2)?.toLongOrNull()) {
                pending[repo] = Pending(file, fields.first(), code)
            } else {
                records(context).edit().remove(repo).apply()
            }
        }
    }

    fun installed(context: Context, packageCodes: Map<String, Long>) {
        for ((repo, entry) in pending.toMap()) {
            if ((packageCodes[entry.packageId] ?: -1L) >= entry.code || !entry.file.exists()) {
                records(context).edit().remove(repo).apply()
                pending.remove(repo)
                messages.remove(repo)
                entry.file.delete()
            }
        }
    }

    fun start(context: Context, repository: String, preferred: String, updating: Boolean,
              options: NetworkOptions, chosen: SourceSelection, expectedPackage: String = "", preview: Boolean = false,
              catalogId: String = repository, verifiedTag: String = "") {
        if (downloadBusy) return
        val transfer = TransferControl()
        control = transfer
        paused = false
        cancelled = false
        downloadBusy = true
        activeRepository = catalogId
        messages.remove(catalogId)
        downloadPercent = -1
        downloadText = "正在获取官方发布信息…"
        updateDownload = updating
        val downloader = ApkDownloader(context)
        Thread {
            var temporary: File? = null
            try {
                transfer.checkpoint()
                val asset = downloader.findLatestApk(repository, options, preferred, preview, verifiedTag)
                main.post { downloadText = DownloadSources.explain(asset, chosen) }
                var previous = -1
                val file = downloader.download(asset, options, chosen,
                    { value ->
                        if (value != previous) {
                            previous = value
                            main.post { downloadPercent = value }
                        }
                    },
                    { text ->
                        previous = -1
                        main.post { downloadText = text; downloadPercent = -1 }
                    },
                    transfer::checkpoint
                )
                temporary = file
                transfer.checkpoint()
                if (expectedPackage.isNotBlank()) {
                    @Suppress("DEPRECATION")
                    val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                    if (archive == null || archive.packageName != expectedPackage) {
                        file.delete()
                        error("安装包与目录中的应用包名不匹配")
                    }
                    @Suppress("DEPRECATION")
                    val installed = try {
                        context.packageManager.getPackageInfo(expectedPackage, 0)
                    } catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
                    if (installed != null && archive.longVersionCode < installed.longVersionCode) {
                        file.delete()
                        error("安装包版本低于本机版本")
                    }
                }
                if (repository.equals(SelfUpdater.REPOSITORY, ignoreCase = true) && !SelfUpdater.matchingSigner(context, file)) {
                    file.delete()
                    main.post {
                        downloadText = "更新包签名与当前安装版本不一致，已拒绝覆盖安装。"
                        messages[catalogId] = downloadText
                        downloadBusy = false
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                        ?: error("无法读取 APK 版本")
                    val destination = savedApk(context, catalogId)
                    // Commit the verified file on the UI thread so Cancel and completion are ordered.
                    main.post {
                        if (cancelled || !file.renameTo(destination)) {
                            file.delete()
                            downloadText = if (cancelled) "下载已取消" else "下载失败：保存安装包失败"
                            messages[catalogId] = downloadText
                            downloadBusy = false
                            return@post
                        }
                        pending[catalogId] = Pending(destination, info.packageName, info.longVersionCode)
                        records(context).edit().putString(catalogId,
                            "${info.packageName}|${info.longVersionCode}|${destination.length()}").apply()
                        downloadText = "APK 下载完成，等待 Android 系统安装确认"
                        downloadBusy = false
                    }
                }
            } catch (e: Exception) {
                temporary?.delete()
                main.post {
                    downloadText = if (cancelled) "下载已取消" else "下载失败：" + (e.message ?: "网络不可用")
                    messages[catalogId] = downloadText
                    downloadBusy = false
                }
            }
        }.start()
    }
}
