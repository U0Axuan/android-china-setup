package io.github.u0axuan.androidchinasetup

import android.os.Build
import android.net.Uri
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val lightTheme = lightColorScheme(
    primary = Color(0xFF087C75), secondary = Color(0xFF435C78),
    background = Color(0xFFF6F8FA), surface = Color(0xFFFAFCFE))
private val darkTheme = darkColorScheme(
    primary = Color(0xFF75E6C7), secondary = Color(0xFF9CC6E8),
    background = Color(0xFF0B121A), surface = Color(0xFF101923))

@Composable
fun AndroidChinaTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = androidx.compose.ui.platform.LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> darkTheme
        else -> lightTheme
    }
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(28.dp)),
        content = content
    )
}

/** One keyed LazyColumn. Pulling past its top refreshes the cloud catalog. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogHome(
    searching: Boolean, searchKey: String,
    apps: List<CatalogApp>, updatableApps: List<CatalogApp>, busy: Boolean,
    installed: Map<String, String>, metadata: Map<String, UpstreamInfo>, onInstall: (String) -> Unit,
    refreshing: Boolean, onRefresh: () -> Unit,
    announcement: Announcement?, onHideAnnouncement: () -> Unit,
    onVisible: (CatalogApp) -> Unit, onHidden: (CatalogApp) -> Unit, onDetails: (CatalogApp) -> Unit, onDownload: (CatalogApp) -> Unit
) {
    val groups = remember(apps, updatableApps) {
        val updatableIds = updatableApps.mapTo(hashSetOf()) { it.catalogId }
        val regular = Catalog.grouped(apps.filterNot { it.catalogId in updatableIds })
        if (updatableApps.isEmpty()) regular else listOf("可更新应用" to updatableApps) + regular
    }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(searching, searchKey) {
        if (searching) state.scrollToItem(0)
    }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh,
        modifier = Modifier.fillMaxHeight().widthIn(max = 760.dp).fillMaxWidth()) {
        LazyColumn(
            state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (searching && apps.isEmpty()) item(key = "empty") {
                Text(if (LocalEnglish.current) "No matches. Try another keyword or filter." else "没有匹配的应用，试试其他关键词或筛选条件。",
                    Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!searching) item(key = "intro", contentType = "intro") {
                Column(Modifier.padding(bottom = 6.dp)) {
                    Text(ui("精选 Android 开源应用"), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                    Text(if (LocalEnglish.current) "${apps.size} apps · ${groups.size} categories · Android 11+" else "${apps.size} 个项目 · ${groups.size} 个分类 · Android 11+",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!searching) announcement?.let { notice ->
                item(key = "announcement") {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val message = notice.message(LocalEnglish.current)
                            var expanded by rememberSaveable(notice.id) { mutableStateOf(false) }
                            val readLabel = if (LocalEnglish.current) "Read announcement" else "查看完整公告"
                            Box(Modifier.weight(1f).heightIn(min = 48.dp)
                                .semantics { contentDescription = readLabel }
                                .clickable(onClickLabel = readLabel) { expanded = true },
                                contentAlignment = Alignment.CenterStart) {
                                Text(message, Modifier.basicMarquee(iterations = Int.MAX_VALUE, velocity = 32.dp),
                                    maxLines = 1, softWrap = false, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (expanded) {
                                AlertDialog(onDismissRequest = { expanded = false },
                                    title = { Text(ui("公告")) },
                                    text = { SelectionContainer {
                                        Text(message, Modifier.verticalScroll(rememberScrollState()))
                                    } },
                                    confirmButton = {
                                        TextButton(onClick = { expanded = false }) { Text(ui("关闭")) }
                                    })
                            }
                            TextButton(onClick = onHideAnnouncement) {
                                Text(ui("隐藏"))
                            }
                        }
                    }
                }
            }
            groups.forEach { (category, entries) ->
                item(key = "cat:$category", contentType = "category") {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(ui(category), modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (category == "可更新应用") MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Text(entries.size.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(entries, key = { it.name }, contentType = { "app" }) { app ->
                    androidx.compose.runtime.DisposableEffect(app.catalogId, app.logoPath, app.apkSelector) {
                        onVisible(app)
                        onDispose { onHidden(app) }
                    }
                    CatalogRow(app, busy, metadata[app.catalogId], installed[app.packageName], onInstall, onDetails, onDownload)
                }
            }
        }
    }
}

@Composable
private fun CatalogRow(
    app: CatalogApp, busy: Boolean, upstream: UpstreamInfo?, installed: String?,
    onInstall: (String) -> Unit, onDetails: (CatalogApp) -> Unit, onDownload: (CatalogApp) -> Unit
) {
    val versions = AppVersions(installed, upstream?.version.orEmpty().ifBlank { app.releaseVersion }, app.repository == "ppy/osu")
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically) {
                CatalogIcon(app, installed, upstream)
                Spacer(Modifier.width(12.dp))
                Column(
                    Modifier.weight(1f)
                        .sizeIn(minHeight = 48.dp)
                        .clickable(onClickLabel = "查看" + app.name + "详情") { onDetails(app) },
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(app.name, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    ProjectMetadata(versions, upstream, app.canDownload, app.statsSource.isNotBlank())
                    val summary = remember(app.summary) { ReadmeDocument.plainText(app.summary) }
                    Text(summary, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (app.notice.isNotBlank()) {
                        Text(app.notice, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (app.risk == "high") MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.tertiary)
                    }
                }
                Spacer(Modifier.width(4.dp))
                if (app.canDownload) {
                    PackageAction(app, versions, busy, false, onInstall, onDownload)
                } else {
                    TextButton(onClick = { onDetails(app) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) { Text(ui("查看")) }
                }
            }
            PackageProgress(app)
        }
    }
}

@Composable
private fun ProjectMetadata(versions: AppVersions, upstream: UpstreamInfo?, downloadable: Boolean, hasStats: Boolean) {
    if (versions.majorUpdate && downloadable) {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.small) {
            Text(ui("大版本更新"), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
    val version = versions.describe(LocalEnglish.current).ifBlank { if (downloadable) "上游版本待确认" else "" }
    val date = upstream?.releaseDate()
    val english = LocalEnglish.current
    val text = listOfNotNull(version.takeIf { it.isNotBlank() },
        date?.let { if (english) "Released $it" else "发布于 $it" },
        upstream?.stars?.let(::compactStars) ?: if (hasStats) "⭐ —" else null).joinToString("  ·  ")
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PackageAction(app: CatalogApp, versions: AppVersions, busy: Boolean, detail: Boolean,
                          install: (String) -> Unit, download: (CatalogApp) -> Unit) {
    val repo = app.catalogId
    val running = busy && DownloadTask.activeRepository == repo
    val ready = DownloadTask.pending.containsKey(repo)
    val failed = DownloadTask.messages[repo]?.startsWith("下载失败") == true
    val label = when {
        running -> "下载中"
        ready -> "安装"
        failed -> "重试"
        detail && versions.action == "下载" -> "下载官方 APK"
        else -> versions.action
    }
    val enabled = !running && (ready || (!busy && versions.canInstall))
    val click = { if (ready) install(repo) else download(app) }
    if (detail) {
        Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(ui(label)) }
    } else {
        TextButton(onClick = click, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(ui(label)) }
    }
}

@Composable
private fun PackageProgress(app: CatalogApp) {
    val running = DownloadTask.downloadBusy && DownloadTask.activeRepository == app.catalogId
    val message = DownloadTask.messages[app.catalogId]
    if (running) {
        val percent = DownloadTask.downloadPercent
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (percent < 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text(if (percent < 0) DownloadTask.downloadText else "下载进度 $percent%",
                style = MaterialTheme.typography.labelSmall)
            TransferActions()
        }
    } else if (message != null) {
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun TransferActions() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val cancelling = DownloadTask.cancelled
        val paused = DownloadTask.paused
        TextButton(onClick = DownloadTask::togglePause, enabled = !cancelling) {
            Text(ui(if (paused) "继续下载" else "暂停下载"))
        }
        TextButton(onClick = DownloadTask::cancel, enabled = !cancelling) {
            Text(ui(if (cancelling) "正在取消…" else "取消下载"))
        }
    }
}

@Composable
internal fun AnnouncementHistoryDialog(history: List<Announcement>, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(ui("历史公告")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (history.isEmpty()) item { Text(ui("暂无公告")) }
                items(history, key = { it.id }) { entry ->
                    Column {
                        if (entry.id.startsWith("v")) Text(entry.id, style = MaterialTheme.typography.titleSmall)
                        Text(entry.message(LocalEnglish.current))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(ui("关闭")) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogDetail(
    app: CatalogApp, busy: Boolean, upstream: UpstreamInfo?, installed: String?,
    onInstall: (String) -> Unit, onPreview: (CatalogApp) -> Unit,
    onDismiss: () -> Unit, onDownload: (CatalogApp) -> Unit,
    openUrl: (String) -> Unit
) {
    val versions = AppVersions(installed, upstream?.version.orEmpty().ifBlank { app.releaseVersion }, app.repository == "ppy/osu")
    val context = LocalContext.current.applicationContext
    val repo = app.readmeRepository
    val documentSource = app.statsSource
    val reader = remember(documentSource) { ReadmeReader(context, documentSource) }
    var index by remember(reader) { mutableStateOf(reader.cachedIndex()) }
    var choice by rememberSaveable(documentSource) { mutableStateOf(reader.choice()) }
    var retry by remember(reader) { mutableStateOf(0) }
    var discoveryFailed by remember(reader) { mutableStateOf(false) }
    LaunchedEffect(reader, retry) {
        if (documentSource.isNotBlank()) {
            discoveryFailed = false
            val result = withContext(Dispatchers.IO) { runCatching { reader.discover() } }
            result.onSuccess { index = it }.onFailure { discoveryFailed = true }
        }
    }
    val current = index
    val path = current?.let { choice?.takeIf(it.paths::contains) ?: ReadmeLanguages.preferred(it.paths, it.original, it.originalTag) }
    var body by remember(reader, path) { mutableStateOf(path?.let(reader::cached).orEmpty()) }
    var failed by remember(reader, path) { mutableStateOf(false) }
    var loading by remember(reader, path) { mutableStateOf(false) }
    LaunchedEffect(reader, current, path, retry) {
        if (current != null && path != null) {
            loading = true
            failed = false
            val result = withContext(Dispatchers.IO) { runCatching { reader.read(current, path) } }
            result.onSuccess { body = it }.onFailure { failed = true }
            loading = false
        }
    }
    val markdown = if (body.isNotBlank()) body else if (path == current?.original) upstream?.readme.orEmpty() else ""
    val fullUrl = if (repo.isBlank() || path == null || current == null) app.readmeUrl else
        "https://github.com/$repo/blob/${Uri.encode(current.ref, "/")}/${Uri.encode(path, "/")}"
    val documentUrl = fullUrl.takeIf { path != null && current != null }
    var preview by rememberSaveable(documentSource) { mutableStateOf(true) }
    val sourceOnly = markdown.length > 512 * 1024 && app.risk != "high"
    val canViewSource = app.risk != "high" && body.isNotBlank() && !sourceOnly
    val showSource = sourceOnly || (canViewSource && !preview)
    val sourceBlocks = remember(markdown, showSource) {
        if (showSource) ReadmeSource.blocks(markdown) else emptyList()
    }
    var parts by remember(markdown, documentUrl, app.risk, showSource) {
        mutableStateOf(emptyList<ReadmePart>())
    }
    var parsing by remember(markdown, documentUrl, app.risk, showSource) {
        mutableStateOf(!showSource && markdown.isNotBlank())
    }
    LaunchedEffect(markdown, documentUrl, app.risk, showSource) {
        if (!parsing) return@LaunchedEffect
        parts = withContext(Dispatchers.Default) {
            if (app.risk == "high") projectOverview(ReadmeDocument.parse(markdown.take(512 * 1024), documentUrl))
            else ReadmeDocument.parse(markdown, documentUrl)
        }
        parsing = false
    }
    val summaryParts = remember(app.summary, documentUrl) { ReadmeDocument.parse(app.summary, documentUrl) }
    val snapshotParts = remember(app.readmeSnapshot, documentUrl) { ReadmeDocument.parse(app.readmeSnapshot, documentUrl) }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "project-summary") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(ui(app.category), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        LicenseButton(app, app.statsSource.ifBlank { repo }, upstream?.license, openUrl)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CatalogIcon(app, installed, upstream)
                        Spacer(Modifier.width(12.dp))
                        Text(app.name, style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        summaryParts.forEach { ReadmePartItem(it) }
                    }
                    ProjectMetadata(versions, upstream, app.canDownload, app.statsSource.isNotBlank())
                    if (app.statsSource.isNotBlank()) {
                        val source = app.statsSource
                        Text(if (source.startsWith("gitlab:")) "GitLab · " + source.removePrefix("gitlab:")
                            else "GitHub · $source", style = MaterialTheme.typography.bodySmall)
                    }
                    if (app.notice.isNotBlank()) {
                        Text(app.notice, style = MaterialTheme.typography.bodyMedium,
                            color = if (app.risk == "high") MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (app.canDownload) {
                        PackageAction(app, versions, busy, true, onInstall, onDownload)
                        PackageProgress(app)
                        if (app.repository == "ppy/osu") {
                            TextButton(onClick = { onPreview(app) }, enabled = !busy) { Text(ui("下载 tachyon 预览版")) }
                        }
                    } else if (app.risk == "high" && !app.metadataOnly) {
                        Text(ui("高风险系统工具仅展示原项目，不在本工具内自动下载或运行提权程序。"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                    }
                    val via = app.packageName == "mark.via.gp"
                    if (app.packageName == "org.fdroid.fdroid") {
                        OutlinedButton(onClick = { openUrl("https://f-droid.org/F-Droid.apk") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(if (LocalEnglish.current) "Download official APK" else "下载官方 APK")
                        }
                    }
                    if (app.risk != "high" && fullUrl != app.homepage) OutlinedButton(onClick = { openUrl(fullUrl) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (via) "Google Play" else ui("阅读原项目 README 全文"))
                    }
                    OutlinedButton(onClick = { openUrl(app.homepage) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(when {
                            app.metadataOnly -> ui("访问原项目")
                            via -> if (LocalEnglish.current) "Download Via Global APK" else "下载 Via 全球版 APK"
                            app.packageName == "org.fdroid.fdroid" -> "GitLab · fdroid/fdroidclient"
                            else -> ui("访问原项目")
                        })
                    }
                    if (repo.isNotBlank()) {
                        TextButton(onClick = { openUrl("https://github.com/$repo") }) {
                            Text(ui("⭐ 给项目点 Star"))
                        }
                    }
                    HorizontalDivider()
                    Text(when {
                        showSource -> if (LocalEnglish.current) "README source" else "README 原文"
                        parts.isEmpty() -> ui("README 快照")
                        app.risk == "high" -> if (LocalEnglish.current) "Upstream README excerpts" else "原作者 README 节选"
                        else -> ui("原作者 README")
                    },
                        style = MaterialTheme.typography.titleMedium)
                    if (current != null && path != null && current.paths.size > 1) {
                        ReadmeLanguagePicker(current, path) { choice = it; reader.select(it) }
                    }
                    if (canViewSource) {
                        TextButton(onClick = { preview = !preview }) {
                            Text(if (showSource) {
                                if (LocalEnglish.current) "Markdown preview" else "排版预览"
                            } else if (LocalEnglish.current) "README source" else "README 原文")
                        }
                    }
                    if (parsing || (loading && body.isBlank())) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (discoveryFailed && !failed) TextButton(onClick = { retry++ }) { Text(ui("获取 README 语言列表 · 重试")) }
                    if (failed) TextButton(onClick = { retry++ }) {
                        Text(if (body.isBlank()) ui("此语言暂时无法加载 · 重试") else ui("正在显示缓存 · 重新获取"))
                    }
                    Text(when {
                        sourceOnly -> if (LocalEnglish.current) "Large document · source" else "长文档 · 原文模式"
                        parsing -> if (LocalEnglish.current) "Rendering…" else "正在排版…"
                        showSource -> path.orEmpty()
                        parts.isEmpty() -> ui("离线摘要")
                        app.risk == "high" -> if (LocalEnglish.current) "Overview and attribution only" else "展示简介、声明及署名等内容，省略操作步骤"
                        else -> path ?: "Markdown"
                    },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (showSource) {
                items(sourceBlocks.size, key = { "source-" + it }) { index ->
                    SelectionContainer {
                        Text(sourceBlocks[index], fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else if (!parsing && parts.isEmpty()) {
                item(key = "offline-readme") {
                    Surface(shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            snapshotParts.forEach { ReadmePartItem(it) }
                        }
                    }
                }
            } else {
                items(parts.size, key = { "readme-" + it }) { index ->
                    ReadmePartItem(parts[index])
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadmeLanguagePicker(index: ReadmeIndex, active: String, choose: (String) -> Unit) {
    val paths = index.paths
    fun label(path: String) = ReadmeLanguages.label(path, index.originalTag.takeIf { path == index.original })
    var expanded by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        if (paths.size <= 3 && maxWidth >= (paths.size * 108 * fontScale).dp) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                paths.forEachIndexed { index, path ->
                    SegmentedButton(selected = path == active, onClick = { choose(path) },
                        shape = SegmentedButtonDefaults.itemShape(index, paths.size),
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(ui(label(path))) }
                }
            }
        } else {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(ui("README 语言 · ") + ui(label(active)))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                paths.forEach { path ->
                    DropdownMenuItem(text = { Text(ui(label(path))) },
                        modifier = Modifier.semantics { selected = path == active },
                        trailingIcon = { if (path == active) Text("✓") },
                        onClick = { expanded = false; choose(path) })
                }
            }
        }
    }
}

@Composable
private fun ReadmePart.annotatedText(): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return remember(this, colors.primary, colors.surfaceContainerHigh) {
        AnnotatedString.Builder(text).apply {
            spans.forEach { span ->
                when (span.kind) {
                    MarkdownSpan.Kind.STRIKE -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), span.start, span.end)
                    MarkdownSpan.Kind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), span.start, span.end)
                    MarkdownSpan.Kind.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), span.start, span.end)
                    MarkdownSpan.Kind.CODE -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace,
                        background = colors.surfaceContainerHigh), span.start, span.end)
                    MarkdownSpan.Kind.LINK -> span.url?.let { url ->
                        addLink(LinkAnnotation.Url(url, TextLinkStyles(style = SpanStyle(
                            color = colors.primary, textDecoration = TextDecoration.Underline))), span.start, span.end)
                    }
                }
            }
        }.toAnnotatedString()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadmeImages(part: ReadmePart) {
    val context = LocalContext.current
    val handler = androidx.compose.ui.platform.LocalUriHandler.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        part.images.forEach { image ->
            val request = remember(context, image.url) {
                val builder = coil.request.ImageRequest.Builder(context).data(image.url)
                    .decoderFactory(coil.decode.SvgDecoder.Factory())
                if (image.isBadge) builder.size(960, 96) else builder.size(1080, 1440)
                builder.build()
            }
            val open = Modifier.clickable {
                runCatching { handler.openUri(image.href ?: image.url) }
            }
            if (image.isBadge) {
                // Keep live values (release, build, etc.) that alt text alone cannot convey.
                var ratio by remember(image.url) { mutableStateOf(5f) }
                var failed by remember(image.url) { mutableStateOf(false) }
                if (failed) {
                    Text(image.alt.ifBlank { "↗ " + image.url.substringBefore('?').substringAfterLast('/') },
                        modifier = open, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                } else {
                    coil.compose.AsyncImage(
                        model = request, contentDescription = image.alt,
                        modifier = Modifier.widthIn(max = 240.dp).height(22.dp)
                            .width((22f * ratio).dp).then(open),
                        onSuccess = { state ->
                            val icon = state.result.drawable
                            if (icon.intrinsicHeight > 0 && icon.intrinsicWidth > 0) {
                                ratio = icon.intrinsicWidth.toFloat() / icon.intrinsicHeight
                            }
                        },
                        onError = { failed = true })
                }
            } else {
                coil.compose.SubcomposeAsyncImage(
                    model = request, contentDescription = image.alt,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp, max = 420.dp).then(open),
                    error = { Text(image.alt.ifBlank { "↗ " + image.url.substringAfterLast('/') }) })
            }
        }
    }
}

@Composable
private fun ReadmePartItem(part: ReadmePart) {
    if (part.images.isNotEmpty()) {
        Column(Modifier.fillMaxWidth()) {
            ReadmeImages(part)
            if (part.text.isNotBlank()) ReadmePartItem(part.copy(images = emptyList()))
        }
        return
    }
    when (part.type) {
        ReadmePart.Type.HEADING -> {
            val typography = MaterialTheme.typography
            Text(part.annotatedText(),
                modifier = Modifier.semantics { heading() },
                style = when (part.depth) {
                    1 -> typography.titleLarge
                    2 -> typography.titleMedium
                    else -> typography.titleSmall
                },
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface)
        }
        ReadmePart.Type.CODE -> {
            Surface(shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                SelectionContainer {
                    Text(part.annotatedText(),
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState()).padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace)
                }
            }
        }
        ReadmePart.Type.QUOTE -> {
            Surface(shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                SelectionContainer {
                    Text(part.annotatedText(), Modifier.fillMaxWidth().padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        ReadmePart.Type.TABLE -> {
            Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                part.rows.forEachIndexed { index, cells ->
                    Row(Modifier.background(if (index == 0) MaterialTheme.colorScheme.surfaceContainerHigh
                        else MaterialTheme.colorScheme.surfaceContainerLow)) {
                        cells.forEach { cell ->
                            Column(Modifier.width(156.dp).padding(10.dp)) {
                                if (cell.images.isNotEmpty()) ReadmeImages(cell)
                                if (cell.text.isNotBlank()) SelectionContainer {
                                    Text(cell.annotatedText(), style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                    HorizontalDivider(Modifier.width((156 * cells.size).dp))
                }
            }
        }
        ReadmePart.Type.RULE -> HorizontalDivider()
        ReadmePart.Type.BULLET -> SelectionContainer {
            Text(part.annotatedText(),
                Modifier.fillMaxWidth().padding(start = ((part.depth - 1).coerceIn(0, 3) * 12).dp),
                style = MaterialTheme.typography.bodyMedium)
        }
        ReadmePart.Type.PARAGRAPH -> SelectionContainer {
            Text(part.annotatedText(), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
