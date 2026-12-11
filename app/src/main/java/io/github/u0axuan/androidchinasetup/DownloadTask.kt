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
    var downloadedFile by mutableStateOf<File?>(null)
        private set
    var updateDownload by mutableStateOf(false)
        private set

    fun start(context: Context, repository: String, preferred: String, updating: Boolean,
              options: NetworkOptions, chosen: SourceSelection, expectedPackage: String = "") {
        if (downloadBusy) return
        downloadBusy = true
        downloadPercent = 0
        downloadText = "正在获取官方发布信息…"
        downloadedFile = null
        updateDownload = updating
        val downloader = ApkDownloader(context)
        Thread {
            try {
                val asset = downloader.findLatestApk(repository, options, preferred)
                main.post { downloadText = DownloadSources.explain(asset, chosen) }
                var previous = -1
                val file = downloader.download(asset, options, chosen,
                    { value ->
                        if (value != previous) {
                            previous = value
                            main.post { downloadPercent = value }
                        }
                    },
                    { text -> main.post { downloadText = text } }
                )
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
                if (updating && !SelfUpdater.matchingSigner(context, file)) {
                    file.delete()
                    main.post {
                        downloadText = "更新包签名与当前安装版本不一致，已拒绝覆盖安装。"
                        downloadBusy = false
                    }
                } else {
                    main.post {
                        downloadedFile = file
                        downloadText = "APK 下载完成，等待 Android 系统安装确认"
                        downloadBusy = false
                    }
                }
            } catch (e: Exception) {
                main.post {
                    downloadText = "下载失败：" + (e.message ?: "网络不可用")
                    downloadBusy = false
                }
            }
        }.start()
    }
}
