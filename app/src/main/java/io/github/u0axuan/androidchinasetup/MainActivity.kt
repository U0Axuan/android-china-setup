package io.github.u0axuan.androidchinasetup

import kotlinx.coroutines.launch
import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.u0axuan.androidchinasetup.DownloadTask.downloadBusy
import io.github.u0axuan.androidchinasetup.DownloadTask.downloadPercent
import io.github.u0axuan.androidchinasetup.DownloadTask.downloadText
import io.github.u0axuan.androidchinasetup.DownloadTask.updateDownload

class MainActivity : ComponentActivity() {
    private var resumeGeneration by mutableIntStateOf(0)
    private var notificationProject by mutableStateOf<String?>(null)
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        notificationProject = intent.getStringExtra(DownloadService.EXTRA_PROJECT)
    }

    override fun onResume() {
        super.onResume()
        resumeGeneration++
        DownloadTask.resume(applicationContext)
    }

    private fun openWebsite(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val bundled = runCatching { Catalog.read(this) }.getOrDefault(emptyList())
        val apps = CatalogRepository.load(this, bundled)
        DownloadTask.restore(this)
        notificationProject = intent.getStringExtra(DownloadService.EXTRA_PROJECT)
        MirrorRegistry.load(this)
        Thread { runCatching { MirrorRegistry.refreshDaily(this) } }.start()
        val prefs = getSharedPreferences("preferences", MODE_PRIVATE)
        @Suppress("DEPRECATION")
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "0.7.0-dev"
        setContent {
            AndroidChinaTheme {
                AppRoot(apps, prefs, version)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun AppRoot(initialApps: List<CatalogApp>, prefs: SharedPreferences, version: String) {
        var english by rememberSaveable { mutableStateOf(prefs.getBoolean("english", false)) }
        var announcementFeed by remember { mutableStateOf(Announcements.cached(applicationContext)) }
        var dismissedAnnouncement by remember { mutableStateOf(prefs.getString("hiddenAnnouncement", "").orEmpty()) }
        val announcement = announcementFeed.current
        var showAnnouncementHistory by rememberSaveable { mutableStateOf(false) }
        var confirmUpdates by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            announcementFeed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                Announcements.refresh(applicationContext)
            }
        }
        var apps by remember { mutableStateOf(initialApps) }
        var installed by remember { mutableStateOf(emptyMap<String, String>()) }
        LaunchedEffect(apps, resumeGeneration) {
            val packages = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                apps.map { it.packageName }.filter { it.isNotBlank() }.distinct().mapNotNull { id ->
                    try {
                        @Suppress("DEPRECATION")
                        val info = packageManager.getPackageInfo(id, 0)
                        id to (info.versionName.orEmpty() to info.longVersionCode)
                    } catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
                }.toMap()
            }
            installed = packages.mapValues { it.value.first }
            DownloadTask.installed(applicationContext, packages.mapValues { it.value.second })
        }
        var proxy by remember { mutableStateOf(prefs.getBoolean("proxyEnabled", false)) }
        var proxyType by remember { mutableStateOf(prefs.getString("proxyType", "HTTP") ?: "HTTP") }
        var host by remember { mutableStateOf(prefs.getString("proxyHost", "") ?: "") }
        var port by remember { mutableStateOf(prefs.getString("proxyPort", "") ?: "") }

        fun network() = NetworkOptions(proxy, proxyType, host.trim(), port.toIntOrNull() ?: 0)
        val upstream = remember { UpstreamRepository(this) }
        var cachedMetadata by remember { mutableStateOf(initialApps.filter { it.statsSource.isNotBlank() }
            .associate { it.catalogId to upstream.cached(it.statsSource, it.logoPath, it.catalogId) }) }
        val metadata = remember(apps, cachedMetadata) {
            apps.filter { it.statsSource.isNotBlank() }.associate { app ->
                val cached = cachedMetadata[app.catalogId] ?: UpstreamInfo()
                app.catalogId to cached.withCatalogVersion(app.releaseVersion)
            }
        }
        val visibleIds = remember { mutableSetOf<String>() }
        val metadataPending = remember { mutableSetOf<String>() }
        val metadataSemaphore = remember { java.util.concurrent.Semaphore(4) }
        fun loadMetadata(app: CatalogApp, force: Boolean = false) {
            val id = app.catalogId
            if (id.isBlank() || (!force && !upstream.isStale(id, app.packageName in installed))) return
            synchronized(metadataPending) {
                if (!metadataPending.add(id)) return
            }
            val options = network()
            Thread {
                metadataSemaphore.acquireUninterruptibly()
                try {
                    val result = if (app.canDownload)
                        upstream.update(app.repository, app.logoPath, app.apkSelector, id, options)
                    else upstream.projectStats(app.statsSource, id, options)
                    runOnUiThread { cachedMetadata = cachedMetadata + (id to result) }
                } finally {
                    metadataSemaphore.release()
                    synchronized(metadataPending) { metadataPending.remove(id) }
                }
            }.start()
        }
        LaunchedEffect(installed, apps, resumeGeneration) {
            apps.filter { it.canDownload && it.packageName in installed }
                .forEach { loadMetadata(it) }
        }
        val downloader = remember { ApkDownloader(this) }
        val benchmark = remember { SourceBenchmarker() }
        var settingsOpen by rememberSaveable { mutableStateOf(false) }
        var downloadSettingsOpen by rememberSaveable { mutableStateOf(false) }
        var detailName by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(notificationProject, apps) {
            val project = notificationProject ?: return@LaunchedEffect
            if (project == SelfUpdater.REPOSITORY) {
                settingsOpen = true
                downloadSettingsOpen = false
            } else {
                detailName = apps.firstOrNull { it.catalogId == project }?.name ?: return@LaunchedEffect
                settingsOpen = false
            }
            notificationProject = null
        }
        val detail = apps.firstOrNull { it.name == detailName }
        var sourceId by remember {
            mutableStateOf(prefs.getString("sourceId", DownloadSources.AUTO) ?: DownloadSources.AUTO)
        }
        var customs by remember {
            mutableStateOf(DownloadSources.fromJson(prefs.getString("customSources", "[]") ?: "[]"))
        }
        var speedBusy by remember { mutableStateOf(false) }
        var speedText by remember { mutableStateOf("点击开始测速，检测下载源延迟和采样速率") }
        var probes by remember { mutableStateOf(mapOf<String, ProbeResult>()) }
        var updateBusy by remember { mutableStateOf(false) }
        var updateStatus by remember { mutableStateOf("尚未检查更新") }
        var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
        var catalogBusy by remember { mutableStateOf(false) }
        var catalogStatus by remember {
            mutableStateOf("已加载 ${apps.size} 个项目 · 可手动更新在线目录")
        }

        fun sources() = SourceSelection(sourceId, customs.toList())
        fun chooseSource(id: String) {
            sourceId = id
            prefs.edit().putString("sourceId", id).apply()
        }
        fun saveCustom(sources: List<MirrorSource>) {
            customs = DownloadSources.uniqueCustomSources(sources)
            prefs.edit().putString("customSources", DownloadSources.toJson(customs)).apply()
        }
        fun addCustom(source: MirrorSource): Boolean {
            val valid = DownloadSources.validPrefix(source.prefix) ?: return false
            if (customs.size >= 12 ||
                (DownloadSources.presets + customs).any {
                    DownloadSources.validPrefix(it.prefix) == valid
                }) return false
            saveCustom(customs + source.copy(prefix = valid))
            chooseSource(source.id)
            return true
        }
        fun removeCustom(id: String) {
            saveCustom(customs.filterNot { it.id == id })
            if (sourceId == id) chooseSource(DownloadSources.AUTO)
        }

        fun downloadRequest(app: CatalogApp?, updating: Boolean, preview: Boolean = false): DownloadRequest {
            val repository = if (updating) SelfUpdater.REPOSITORY else app?.repository.orEmpty()
            return DownloadRequest(
                repository = repository,
                catalogId = app?.catalogId ?: repository,
                title = app?.name ?: "Android China Setup",
                preferred = app?.apkSelector.orEmpty(),
                updating = updating,
                options = network(),
                sources = sources(),
                expectedPackage = app?.packageName.orEmpty(),
                preview = preview,
                verifiedTag = app?.releaseVersion.orEmpty().takeIf { app?.edition?.isNotBlank() == true }.orEmpty()
            )
        }

        fun startDownloads(requests: List<DownloadRequest>) {
            DownloadTask.start(applicationContext, requests)
            if (downloadBusy && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !prefs.getBoolean("downloadNotificationAsked", false)) {
                prefs.edit().putBoolean("downloadNotificationAsked", true).apply()
                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        fun startDownload(app: CatalogApp?, updating: Boolean, preview: Boolean = false) {
            if (downloadBusy) return
            val request = downloadRequest(app, updating, preview)
            if (request.repository.isBlank()) return
            if (updating) settingsOpen = true
            startDownloads(listOf(request))
        }

        val updatableApps = remember(apps, installed, metadata) { apps.filter { app ->
            val local = installed[app.packageName]
            val latest = metadata[app.catalogId]?.version.orEmpty().ifBlank { app.releaseVersion }
            app.canDownload && local != null &&
                AppVersions(local, latest, app.repository == "ppy/osu").canInstall
        } }
        var searching by rememberSaveable { mutableStateOf(false) }
        var query by rememberSaveable { mutableStateOf("") }
        var filter by rememberSaveable { mutableStateOf(CatalogFilter.ALL) }
        fun closeSearch() {
            searching = false
            query = ""
            filter = CatalogFilter.ALL
        }
        BackHandler(searching && !settingsOpen && detail == null) { closeSearch() }
        val visibleApps = remember(apps, query, filter, installed, updatableApps) {
            searchCatalog(apps, query, filter, installed.keys, updatableApps.mapTo(hashSetOf()) { it.catalogId })
        }
        val visibleUpdates = remember(updatableApps, visibleApps) { updatableApps.filter { it in visibleApps } }
        val updates = visibleUpdates.filterNot { it.catalogId in DownloadTask.pending }
        val installScope = rememberCoroutineScope()
        fun installDownloaded(repo: String) {
            val entry = DownloadTask.pending[repo] ?: return
            val file = entry.file
            runCatching {
                if (!packageManager.canRequestPackageInstalls()) {
                    downloader.openInstallSettings()
                    downloadText = "请允许安装未知应用，然后返回点击安装"
                    DownloadTask.messages[repo] = downloadText
                } else {
                    val latest = metadata[repo]?.version.orEmpty().ifBlank {
                        apps.firstOrNull { it.catalogId == repo }?.releaseVersion.orEmpty()
                    }
                    installScope.launch {
                        @Suppress("DEPRECATION")
                        val invalid = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val apk = packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                            val local = try {
                                packageManager.getPackageInfo(entry.packageId, 0).longVersionCode
                            } catch (_: PackageManager.NameNotFoundException) { null }
                            apk == null || apk.packageName != entry.packageId ||
                                apk.longVersionCode != entry.code ||
                                staleUpdate(entry.code, local, apk.versionName.orEmpty(),
                                    if (entry.packageId == "run.w10m.app") latest else "")
                        }
                        if (DownloadTask.pending[repo] !== entry) return@launch
                        if (invalid) {
                            DownloadTask.discardStale(applicationContext, repo, entry)
                            resumeGeneration++
                        } else {
                            runCatching { downloader.requestInstall(file) }.onFailure {
                                DownloadTask.messages[repo] = "无法打开系统安装器：" + it.message
                            }
                        }
                    }
                }
            }.onFailure { downloadText = "无法打开系统安装器：" + it.message; DownloadTask.messages[repo] = downloadText }
        }

        fun startBenchmark() {
            if (speedBusy) return
            speedBusy = true
            probes = emptyMap()
            speedText = "准备测速样本…"
            val net = network()
            val source = sources()
            Thread {
                try {
                    val asset = downloader.findLatestApk("zhanghai/MaterialFiles", net)
                    if (!DownloadSources.validatedDigest(asset)) {
                        runOnUiThread {
                            speedText = "官方发布信息缺少 SHA-256，无法安全测试镜像"
                            speedBusy = false
                        }
                        return@Thread
                    }
                    runOnUiThread { speedText = "正在测试各节点…" }
                    var passed = 0
                    val measured = mutableMapOf<String, ProbeResult>()
                    benchmark.test(asset, net, source) { result ->
                        measured[result.id] = result
                        if (result.latencyMs != null) passed++
                        runOnUiThread { probes = probes + (result.id to result) }
                    }
                    downloader.rememberBenchmark(asset, net, source, measured)
                    runOnUiThread {
                        speedText = "测速完成：$passed 个节点可用；已缓存结果，后续下载不再自动测速"
                        speedBusy = false
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        speedText = "测速失败：" + (e.message ?: "需要连接 GitHub API")
                        speedBusy = false
                    }
                }
            }.start()
        }

        fun checkUpdate() {
            if (updateBusy) return
            updateBusy = true
            updateStatus = "正在检查最新发布版本…"
            val net = network()
            Thread {
                try {
                    val info = SelfUpdater.check(net, applicationContext)
                    runOnUiThread {
                        updateInfo = info
                        updateStatus = when {
                            SelfUpdater.isNewer(info.version, version) ->
                                "发现新版本 " + info.version
                            info.indexed -> if (english) "Signed index: " + info.version else "签名清单版本 " + info.version
                            version.contains("-dev") ->
                                "当前为开发版 " + version + "；公开版 " + info.version
                            else -> "已是最新版本（" + version + "）"
                        } + if (info.indexed && SelfUpdater.isNewer(info.version, version)) {
                            if (english) " · Signed index" else " · 签名清单"
                        } else if (info.usedReleasePage) {
                            if (english) " · GitHub Releases" else " · 已通过官方发布页核对"
                        } else ""
                        updateBusy = false
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        updateInfo = null
                        updateStatus = "检查更新失败：" + (e.message ?: "网络错误")
                        updateBusy = false
                    }
                }
            }.start()
        }

        var refreshFeedback by remember { mutableStateOf("") }
        val snackbar = remember { SnackbarHostState() }
        val feedbackText = if (english) {
            when (refreshFeedback) {
                "云端目录已刷新" -> "Cloud catalog refreshed"
                "目录更新失败，已保留离线内容" -> "Refresh failed. Showing offline content."
                else -> ""
            }
        } else refreshFeedback
        LaunchedEffect(feedbackText) {
            if (feedbackText.isNotBlank()) {
                snackbar.showSnackbar(feedbackText, duration = SnackbarDuration.Short)
                refreshFeedback = ""
            }
        }
        fun refreshCatalog(manual: Boolean, fromHome: Boolean = false) {
            if (catalogBusy) return
            if (!manual && !CatalogRepository.shouldAutoRefresh(this)) return
            catalogBusy = true
            catalogStatus = "正在从 GitHub 更新目录…"
            val net = network()
            if (fromHome) refreshFeedback = ""
            if (manual) refreshTargets(apps, installed.keys, visibleIds)
                .forEach { loadMetadata(it, force = true) }
            Thread {
                if (manual) {
                    val latestNotice = Announcements.refresh(applicationContext)
                    runOnUiThread { announcementFeed = latestNotice }
                }
                try {
                    val result = CatalogRepository.refresh(this, net)
                    runOnUiThread {
                        apps = result.apps
                        catalogStatus = result.message
                        if (fromHome) refreshFeedback = "云端目录已刷新"
                        catalogBusy = false
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        catalogStatus = e.message ?: "目录更新失败，已保留离线内容"
                        if (fromHome) refreshFeedback = "目录更新失败，已保留离线内容"
                        catalogBusy = false
                    }
                }
            }.start()
        }

        LaunchedEffect(Unit) {
            checkUpdate()
            refreshCatalog(false)
        }
        BackHandler(settingsOpen) {
            if (downloadSettingsOpen) downloadSettingsOpen = false else settingsOpen = false
        }

        CompositionLocalProvider(LocalEnglish provides english) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                topBar = {
                    TopAppBar(
                        title = {
                            if (searching && !settingsOpen) {
                                val focus = remember { FocusRequester() }
                                LaunchedEffect(Unit) { focus.requestFocus() }
                                OutlinedTextField(value = query, onValueChange = { query = it.take(120) },
                                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                                    singleLine = true, placeholder = {
                                        Text(if (english) "Name, package or repo" else "名称、包名或仓库", maxLines = 1)
                                    }, trailingIcon = {
                                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                                            Icon(Icons.Default.Close, if (english) "Clear" else "清空搜索")
                                        }
                                    })
                            } else Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!settingsOpen) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_launcher_foreground),
                                        contentDescription = "Android China Setup Logo",
                                        modifier = Modifier.size(40.dp).background(
                                            androidx.compose.ui.graphics.Color(0xFF21136D), MaterialTheme.shapes.small)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    if (downloadSettingsOpen && settingsOpen) ui("下载与测速")
                                    else if (settingsOpen) ui("设置") else "Android China Setup",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                        },
                        navigationIcon = {
                            if (searching && !settingsOpen) {
                                IconButton(onClick = { closeSearch() }) {
                                    Icon(Icons.Default.ArrowBack, if (english) "Close search" else "退出搜索")
                                }
                            } else if (settingsOpen) {
                                IconButton(onClick = {
                                    if (downloadSettingsOpen) downloadSettingsOpen = false else settingsOpen = false
                                }) {
                                    Icon(Icons.Default.ArrowBack,
                                        contentDescription = if (downloadSettingsOpen) ui("返回设置") else ui("返回应用列表"))
                                }
                            }
                        },
                        actions = {
                            if (!settingsOpen) {
                                if (!searching) IconButton(onClick = { searching = true }) {
                                    Icon(Icons.Default.Search, if (english) "Search apps" else "搜索应用")
                                }
                                val updateLabel = ui("一键更新")
                                IconButton(
                                    onClick = { confirmUpdates = true },
                                    enabled = !downloadBusy && updates.isNotEmpty()
                                ) {
                                    BadgedBox(badge = {
                                        val count = updates.size
                                        if (count > 0) Badge { Text(count.toString()) }
                                    }) {
                                        Icon(Icons.Default.Refresh, contentDescription = updateLabel)
                                    }
                                }
                                if (!searching) IconButton(onClick = { settingsOpen = true }) {
                                    Icon(Icons.Default.Settings, contentDescription = ui("设置"))
                                }
                            }
                        }
                    )
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                    if (!settingsOpen) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (searching) {
                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    CatalogFilter.values().forEach { option ->
                                        FilterChip(selected = option == filter, onClick = { filter = option },
                                            label = { Text(if (english) option.en else option.zh) })
                                    }
                                    Text(if (english) "${visibleApps.size} results" else "${visibleApps.size} 项",
                                        style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            CatalogHome(
                                searching = searching, searchKey = filter.name + query,
                                apps = visibleApps, updatableApps = visibleUpdates, busy = downloadBusy,
                                metadata = metadata, installed = installed,
                                refreshing = catalogBusy, onRefresh = { refreshCatalog(true, fromHome = true) },
                                announcement = announcement?.takeUnless { it.id == dismissedAnnouncement },
                                onHideAnnouncement = {
                                    dismissedAnnouncement = announcement?.id.orEmpty()
                                    prefs.edit().putString("hiddenAnnouncement", dismissedAnnouncement).apply()
                                },
                                onInstall = ::installDownloaded,
                                onVisible = { app ->
                                    if (app.statsSource.isNotBlank()) {
                                        visibleIds.add(app.catalogId)
                                        loadMetadata(app, force = metadata[app.catalogId]?.logoPath != app.logoPath)
                                    }
                                },
                                onHidden = { visibleIds.remove(it.catalogId) },
                                onDetails = { detailName = it.name },
                                onDownload = { startDownload(it, false) }
                            )
                        }
                    } else {
                        SettingsPage(
                            downloadSettingsOpen = downloadSettingsOpen,
                            setDownloadSettingsOpen = { downloadSettingsOpen = it },
                            model = SettingsUiState(
                                catalogCount = apps.size,
                                catalogStatus = catalogStatus,
                                catalogBusy = catalogBusy,
                                selectedSource = sourceId, customSources = customs,
                                probes = probes, speedText = speedText, speedBusy = speedBusy,
                                proxyEnabled = proxy, proxyType = proxyType,
                                proxyHost = host, proxyPort = port, version = version,
                                updateText = updateStatus, updateBusy = updateBusy,
                                newVersion = updateInfo,
                                downloadBusy = downloadBusy && updateDownload,
                                downloadStatus = if (updateDownload) downloadText else "",
                                downloadPercent = if (updateDownload) downloadPercent else 0,
                                updateReady = SelfUpdater.REPOSITORY in DownloadTask.pending
                            ),
                            announcementHidden = announcement != null && dismissedAnnouncement == announcement.id,
                            restoreAnnouncement = {
                                dismissedAnnouncement = ""
                                prefs.edit().remove("hiddenAnnouncement").apply()
                            },
                            openAnnouncementHistory = { showAnnouncementHistory = true },
                            english = english,
                            setEnglish = {
                                english = it
                                prefs.edit().putBoolean("english", it).apply()
                            },
                            refreshCatalog = { refreshCatalog(true) },
                            chooseSource = ::chooseSource,
                            addSource = ::addCustom, removeSource = ::removeCustom,
                            startSpeedTest = ::startBenchmark,
                            setProxy = {
                                proxy = it
                                prefs.edit().putBoolean("proxyEnabled", it).apply()
                            },
                            setProxyType = {
                                proxyType = it
                                prefs.edit().putString("proxyType", it).apply()
                            },
                            setProxyHost = {
                                host = it
                                prefs.edit().putString("proxyHost", it).apply()
                            },
                            setProxyPort = {
                                port = it.filter(Char::isDigit)
                                prefs.edit().putString("proxyPort", port).apply()
                            },
                            checkUpdate = ::checkUpdate,
                            downloadUpdate = { startDownload(null, true) },
                            installUpdate = { installDownloaded(SelfUpdater.REPOSITORY) },
                            openUrl = ::openWebsite
                        )
                    }
                    val app = detail
                    if (app != null && !settingsOpen) {
                        CatalogDetail(
                            app = app, busy = downloadBusy, upstream = metadata[app.catalogId], installed = installed[app.packageName],
                            onInstall = ::installDownloaded, onPreview = { startDownload(it, false, true) },
                            onDismiss = { detailName = null },
                            onDownload = { startDownload(it, false) },
                            openUrl = ::openWebsite
                        )
                    }
                }
            }
            if (showAnnouncementHistory) {
                AnnouncementHistoryDialog(announcementFeed.history) { showAnnouncementHistory = false }
            }
            if (confirmUpdates && !settingsOpen) {
                AlertDialog(
                    onDismissRequest = { confirmUpdates = false },
                    title = { Text(ui("确认一键更新")) },
                    text = {
                        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                            Text(ui("将依次下载以下应用，请在应用卡片确认安装。"))
                            updates.forEach { Text(it.name, Modifier.padding(top = 6.dp)) }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = updates.isNotEmpty() && !downloadBusy, onClick = {
                            confirmUpdates = false
                            // A previous cancellation must not affect a newly confirmed batch.
                            startDownloads(updates.map { downloadRequest(it, false) })
                        }) { Text(ui("开始下载")) }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmUpdates = false }) { Text(ui("取消")) }
                    }
                )
            }
        }
    }
}
