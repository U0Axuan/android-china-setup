package io.github.u0axuan.androidchinasetup

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import java.io.File

/** Activity state and the single foreground download service are coordinated on the main thread. */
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
    var activeRepository by mutableStateOf("")
        private set

    private var control: TransferControl? = null
    private var service: DownloadService? = null
    private var interrupted = false

    fun togglePause() {
        val owner = service ?: return
        if (cancelled || interrupted) return
        if (!DownloadJournal(owner).setPaused(!paused)) return
        paused = !paused
        control?.pause(paused)
        owner.updateProgress(downloadPercent, paused)
    }

    fun cancel() {
        val owner = service ?: return
        if (cancelled || interrupted) return
        if (!DownloadJournal(owner).clearRequest()) return
        cancelled = true
        paused = false
        control?.cancel()
        owner.updateProgress(downloadPercent, false, cancelling = true)
    }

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

    fun discardStale(context: Context, repo: String, entry: Pending) {
        if (pending[repo] !== entry) return
        records(context).edit().remove(repo).apply()
        pending.remove(repo)
        entry.file.delete()
        messages[repo] = "缓存安装包已过期或无效，请重新下载"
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

    fun start(context: Context, requests: List<DownloadRequest>) {
        if (downloadBusy || requests.isEmpty()) return
        val request = requests.first()
        val journal = DownloadJournal(context)
        if (journal.request() != null) {
            resume(context)
            return
        }
        journal.discardPartial()
        if (!journal.begin(requests)) {
            messages[request.catalogId] = "下载失败：无法保存下载任务"
            return
        }
        launch(context, request, journal)
    }

    fun resume(context: Context) {
        if (downloadBusy) return
        val journal = DownloadJournal(context)
        journal.request()?.let { launch(context, it, journal) }
    }

    private fun launch(context: Context, request: DownloadRequest, journal: DownloadJournal) {
        showStarting(request, journal.paused)
        try {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        } catch (e: IllegalStateException) {
            startFailed(context, request, e)
        } catch (e: SecurityException) {
            startFailed(context, request, e)
        }
    }

    private fun startFailed(context: Context, request: DownloadRequest, error: Exception) {
        DownloadJournal(context).clearRequest()
        downloadText = "下载失败：" + (error.message ?: "无法启动后台下载")
        messages[request.catalogId] = downloadText
        downloadBusy = false
    }

    private fun showStarting(request: DownloadRequest, isPaused: Boolean) {
        interrupted = false
        paused = isPaused
        cancelled = false
        downloadBusy = true
        activeRepository = request.catalogId
        messages.remove(request.catalogId)
        downloadPercent = -1
        downloadText = "正在获取官方发布信息…"
        updateDownload = request.updating
    }

    fun run(owner: DownloadService, request: DownloadRequest, journal: DownloadJournal) {
        if (control != null) return
        showStarting(request, journal.paused)
        val transfer = TransferControl().apply { pause(paused) }
        service = owner
        control = transfer
        val context = owner.applicationContext
        val downloader = ApkDownloader(context)
        Thread {
            try {
                transfer.checkpoint()
                val asset = journal.asset() ?: downloader.findLatestApk(request.repository,
                    request.options, request.preferred, request.preview, request.verifiedTag).also(journal::pin)
                main.post { downloadText = DownloadSources.explain(asset, request.sources) }
                var previous = -1
                val file = downloader.download(asset, request.options, request.sources,
                    { value ->
                        if (value != previous) {
                            previous = value
                            main.post {
                                downloadPercent = value
                                if (!interrupted && !cancelled) owner.updateProgress(value, paused)
                            }
                        }
                    },
                    { text ->
                        previous = -1
                        main.post {
                            downloadText = text
                            downloadPercent = -1
                        }
                    },
                    transfer::checkpoint
                )
                transfer.checkpoint()
                @Suppress("DEPRECATION")
                val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                    ?: error("无法读取 APK 版本")
                val expected = request.expectedPackage
                if (expected.isNotBlank()) {
                    require(archive.packageName == expected) { "安装包与目录中的应用包名不匹配" }
                    @Suppress("DEPRECATION")
                    val installed = try {
                        context.packageManager.getPackageInfo(expected, 0)
                    } catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
                    require(installed == null || archive.longVersionCode > installed.longVersionCode) {
                        "安装包版本未高于本机版本，请刷新发布信息后重试"
                    }
                }
                require(!request.repository.equals(SelfUpdater.REPOSITORY, ignoreCase = true) ||
                    SelfUpdater.matchingSigner(context, file)) {
                    "更新包签名与当前安装版本不一致，已拒绝覆盖安装。"
                }
                // Serialize cancellation and the final rename on the main thread.
                main.post {
                    val destination = savedApk(context, request.catalogId)
                    if (cancelled || interrupted) {
                        finish(owner, request, journal)
                    } else if (!file.renameTo(destination)) {
                        finish(owner, request, journal, "保存安装包失败")
                    } else {
                        val record = "${archive.packageName}|${archive.longVersionCode}|${destination.length()}"
                        val saved = records(context).edit().putString(request.catalogId, record).commit()
                        if (saved) pending[request.catalogId] = Pending(destination, archive.packageName, archive.longVersionCode)
                        finish(owner, request, journal, if (saved) null else "保存安装记录失败")
                    }
                }
            } catch (e: Exception) {
                main.post { finish(owner, request, journal, e.message ?: "网络不可用") }
            }
        }.start()
    }

    fun serviceStopped(owner: DownloadService) {
        if (service !== owner) return
        interrupted = !cancelled
        control?.cancel()
    }

    private fun finish(owner: DownloadService, request: DownloadRequest, journal: DownloadJournal, error: String? = null) {
        val success = !cancelled && !interrupted && error == null
        val next = if (!interrupted) {
            journal.discardPartial()
            if (!cancelled && journal.advance()) journal.request() else null
        } else null
        downloadText = when {
            cancelled -> "下载已取消"
            interrupted -> "后台下载已中断，重新打开应用可继续"
            error != null -> "下载失败：$error"
            else -> "APK 下载完成，等待 Android 系统安装确认"
        }
        if (!success) messages[request.catalogId] = downloadText
        control = null
        service = null
        paused = false
        if (next == null) downloadBusy = false
        owner.finishDownload(success, error != null && !cancelled && !interrupted, next, journal)
    }
}
