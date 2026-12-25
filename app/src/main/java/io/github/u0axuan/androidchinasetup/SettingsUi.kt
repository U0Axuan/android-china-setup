package io.github.u0axuan.androidchinasetup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class SettingsUiState(
    val catalogCount: Int,
    val catalogStatus: String,
    val catalogBusy: Boolean,
    val selectedSource: String,
    val customSources: List<MirrorSource>,
    val probes: Map<String, ProbeResult>,
    val speedText: String,
    val speedBusy: Boolean,
    val proxyEnabled: Boolean,
    val proxyType: String,
    val proxyHost: String,
    val proxyPort: String,
    val version: String,
    val updateText: String,
    val updateBusy: Boolean,
    val newVersion: UpdateInfo?,
    val downloadBusy: Boolean,
    val downloadStatus: String,
    val downloadPercent: Int,
    val updateReady: Boolean
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SettingsPage(
    downloadSettingsOpen: Boolean,
    setDownloadSettingsOpen: (Boolean) -> Unit,
    model: SettingsUiState,
    announcementHidden: Boolean,
    restoreAnnouncement: () -> Unit,
    openAnnouncementHistory: () -> Unit,
    english: Boolean,
    setEnglish: (Boolean) -> Unit,
    refreshCatalog: () -> Unit,
    chooseSource: (String) -> Unit,
    addSource: (MirrorSource) -> Boolean,
    removeSource: (String) -> Unit,
    startSpeedTest: () -> Unit,
    setProxy: (Boolean) -> Unit,
    setProxyType: (String) -> Unit,
    setProxyHost: (String) -> Unit,
    setProxyPort: (String) -> Unit,
    checkUpdate: () -> Unit,
    downloadUpdate: () -> Unit,
    installUpdate: () -> Unit,
    openUrl: (String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var customName by rememberSaveable { mutableStateOf("") }
    var customPrefix by rememberSaveable { mutableStateOf("") }
    var addNotice by remember { mutableStateOf("") }
    val presets = DownloadSources.presets
    val available = remember(presets, model.customSources) { presets + model.customSources }
    val mainState = rememberLazyListState()
    val downloadState = rememberLazyListState()
    val newer = model.newVersion?.takeIf {
        SelfUpdater.isNewer(it.version, model.version)
    }

    LazyColumn(
        state = if (downloadSettingsOpen) downloadState else mainState,
        modifier = Modifier.fillMaxHeight().widthIn(max = 640.dp).fillMaxWidth().imePadding(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp,
            bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "settings-title") {
            Column(Modifier.padding(bottom = 6.dp)) {
                Text(if (downloadSettingsOpen) ui("下载源、镜像测速与网络代理")
                    else ui("应用目录、项目推荐与版本更新"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!downloadSettingsOpen) {
        item(key = "language") {
            SettingsPanel(ui("界面语言")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !english, onClick = { setEnglish(false) }, label = { Text("简体中文") })
                    FilterChip(selected = english, onClick = { setEnglish(true) }, label = { Text("English") })
                }
            }
        }
        item(key = "catalog-refresh") {
            SettingsPanel(ui("应用目录")) {
                Text(if (english) "${model.catalogCount} open-source apps" else "已收录 ${model.catalogCount} 个开源项目",
                    style = MaterialTheme.typography.bodyMedium)
                if (model.catalogStatus.isNotBlank()) Text(ui(model.catalogStatus),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = refreshCatalog, enabled = !model.catalogBusy,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (model.catalogBusy) ui("正在更新…") else ui("刷新应用目录"))
                }
                Text(ui("在线更新只替换应用目录，不下载新 APK；离线时继续使用缓存或内置清单。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "downloads-menu") {
            SettingsPanel(ui("下载与测速")) {
                Text(ui("加速源、节点测速、自定义镜像与代理设置"), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { setDownloadSettingsOpen(true) }, modifier = Modifier.fillMaxWidth()) { Text(ui("进入下载与测速")) }
            }
        }
        item(key = "recommend-app") {
            SettingsPanel(ui("推荐开源应用")) {
                Text(ui("欢迎提交原作者开源项目。必须登录 GitHub，填写原始 GitHub 仓库地址，并提供许可证、发行记录、最近维护及安全检查依据。"), style = MaterialTheme.typography.bodySmall)
                Button(onClick = {
                    openUrl("https://github.com/U0Axuan/android-china-setup/issues/new?template=app-recommendation.yml")
                }, modifier = Modifier.fillMaxWidth()) { Text(ui("登录 GitHub · 提交应用推荐")) }
            }
        }
        item(key = "announcements") {
            SettingsPanel(ui("公告")) {
                if (announcementHidden) {
                    TextButton(onClick = restoreAnnouncement) { Text(ui("恢复首页公告")) }
                }
                TextButton(onClick = openAnnouncementHistory) { Text(ui("历史公告")) }
            }
        }
        }
        if (downloadSettingsOpen) {
        item(key = "speed-card") {
            SettingsPanel(ui("下载加速与测速")) {
                Text(if (english) "${presets.size} mirrors · Checks use GitHub API or Releases. Speed tests measure APK downloads."
                    else "${presets.size} 条镜像线路 · 测速检测 APK 下载，版本检查使用 GitHub API 或官方发布页。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(
                    onClick = startSpeedTest, enabled = !model.speedBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (model.speedBusy) ui("正在测速…") else ui("开始测速"))
                }
                if (model.speedText.isNotBlank()) Text(ui(model.speedText),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item(key = "proxy") {
            SettingsPanel(ui("网络代理")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ui("自定义代理（默认关闭）"))
                        Text(ui("仅本应用使用，不修改系统 VPN"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = model.proxyEnabled, onCheckedChange = setProxy)
                }
                if (model.proxyEnabled) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = model.proxyType == "HTTP",
                            onClick = { setProxyType("HTTP") }, label = { Text("HTTP") })
                        FilterChip(selected = model.proxyType == "SOCKS5",
                            onClick = { setProxyType("SOCKS5") }, label = { Text("SOCKS5") })
                    }
                    OutlinedTextField(model.proxyHost, setProxyHost,
                        label = { Text(ui("代理主机/IP")) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(model.proxyPort, setProxyPort,
                        label = { Text(ui("代理端口")) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
        item(key = "source-auto") {
            MirrorItem("智能优选", "按节点可用性自动择优",
                model.selectedSource == DownloadSources.AUTO, null,
                { chooseSource(DownloadSources.AUTO) })
        }
        item(key = "source-official") {
            MirrorItem("GitHub 官方直连", "不使用第三方下载镜像",
                model.selectedSource == DownloadSources.OFFICIAL,
                model.probes[DownloadSources.OFFICIAL],
                { chooseSource(DownloadSources.OFFICIAL) })
        }
        items(available, key = { "mirror:" + it.id }) { mirror ->
            MirrorItem(mirror.name, mirror.prefix,
                model.selectedSource == mirror.id, model.probes[mirror.id],
                { chooseSource(mirror.id) },
                if (mirror.id.startsWith("custom-")) { { removeSource(mirror.id) } }
                else null
            )
        }
        item(key = "add-source") {
            SettingsPanel(ui("添加自定义加速源")) {
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it.take(40) },
                    label = { Text(ui("源名称")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Next) }),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customPrefix,
                    onValueChange = { customPrefix = it.trim().take(250) },
                    label = { Text(ui("HTTPS 镜像前缀")) },
                    placeholder = { Text("https://mirror.example.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = {
                    focusManager.clearFocus()
                    val valid = DownloadSources.validPrefix(customPrefix)
                    addNotice = when {
                        valid == null -> "请输入合法 HTTPS 源地址"
                        available.any { DownloadSources.validPrefix(it.prefix) == valid } ->
                            "该源已经存在"
                        model.customSources.size >= 12 -> "最多保留 12 个自定义源"
                        else -> {
                            val newSource = MirrorSource(
                                "custom-" + System.currentTimeMillis(),
                                customName.ifBlank { "自定义下载源" }, valid
                            )
                            if (addSource(newSource)) {
                                customName = ""
                                customPrefix = ""
                                "已添加并选中 " + newSource.name
                            } else "添加失败"
                        }
                    }
                }) { Text(ui("添加加速源")) }
                if (addNotice.isNotBlank()) {
                    Text(addNotice, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { openUrl(DownloadSources.CATALOG_PAGE) }) {
                    Text(ui("HiWiki 加速源参考列表"))
                }
                Text(ui("第三方镜像仅在有官方 SHA-256 的情况下启用；测速是短时估算，不能保证长期速度。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
        if (!downloadSettingsOpen) {
        item(key = "about") {
            SettingsPanel(ui("关于与自更新")) {
                Text("Android China Setup v" + model.version)
                Text(ui("Android 11+ · Material 3 · 开源项目索引"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (model.updateText.isNotBlank()) Text(ui(model.updateText), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = checkUpdate, enabled = !model.updateBusy,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (model.updateBusy) ui("正在检查…") else ui("检查更新"))
                }
                if (newer != null) {
                    Button(onClick = downloadUpdate, enabled = !model.downloadBusy,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(if (model.downloadBusy) ui("正在下载更新…") else
                            "下载更新 " + newer.version)
                    }
                }
                if (model.downloadBusy || model.updateReady ||
                    model.downloadStatus.contains("签名")) {
                    Text(ui(model.downloadStatus), style = MaterialTheme.typography.bodySmall)
                }
                if (model.downloadBusy) {
                    LinearProgressIndicator(
                        progress = { model.downloadPercent.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (model.downloadBusy) TransferActions()
                if (model.updateReady) {
                    Button(onClick = installUpdate, modifier = Modifier.fillMaxWidth()) {
                        Text(ui("安装已校验更新（系统确认）"))
                    }
                }
                Text(ui("跨版本覆盖安装必须使用兼容签名；CI Debug 签名可能变化。"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(
                    onClick = { openUrl(SelfUpdater.PROJECT_URL) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(ui("访问原项目（GitHub）")) }
                TextButton(onClick = { openUrl(SelfUpdater.RELEASE_URL) }) {
                    Text(ui("查看 Release 与更新日志"))
                }
                TextButton(onClick = {
                    openUrl(SelfUpdater.PROJECT_URL + "/issues/new")
                }) { Text(ui("反馈问题 / 推荐应用")) }
                TextButton(onClick = { openUrl("https://keepandroidopen.org/") }) {
                    Text(if (english) "Keep Android Open" else "Keep Android Open · 保持 Android 开放")
                }
            }
        }
        }
    }
}

@Composable
private fun SettingsPanel(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = {
                Text(title, style = MaterialTheme.typography.titleMedium)
                content()
            }
        )
    }
}

@Composable
private fun MirrorItem(
    name: String, address: String, selected: Boolean,
    result: ProbeResult?, onSelect: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val foreground = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurface
    val secondaryForeground = if (selected) foreground else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        contentColor = foreground,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = onSelect,
                colors = RadioButtonDefaults.colors(selectedColor = foreground))
            Column(Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                .clickable(onClickLabel = "选择下载源：" + name, onClick = onSelect),
                verticalArrangement = Arrangement.Center) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(address, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = secondaryForeground)
            }
            if (result != null) {
                Column(Modifier.padding(start = 6.dp).widthIn(max = 100.dp), horizontalAlignment = Alignment.End) {
                    Text(if (result.latencyMs == null) ui("不可用")
                         else result.latencyMs.toString() + " ms",
                        style = MaterialTheme.typography.labelMedium)
                    if (result.throughputKBps != null) {
                        Text(String.format(java.util.Locale.US, "%.1f MB/s",
                            result.throughputKBps / 1024.0),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(androidx.compose.material.icons.Icons.Default.Delete, contentDescription = ui("删除"))
                }
            }
        }
    }
}
