package io.github.u0axuan.androidchinasetup

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

// GitHub repository license metadata, 2026-12-17. Only used before the first refresh.
private val offlineLicenses = mapOf(
    "aliothmoon/maa-meow" to "AGPL-3.0",
    "ccch1mneyyy/dsh-go" to "AGPL-3.0",
    "chen08209/flclash" to "GPL-3.0",
    "cyqawa/yunx" to "AGPL-3.0",
    "droid-deck/droiddeck" to "GPL-3.0",
    "eynnzerr/telemetrycleaner" to "MIT",
    "gkd-kit/gkd" to "GPL-3.0",
    "hmascs/ksuroot" to "Apache-2.0",
    "huamurui/zhihu-minus-minus" to "GPL-3.0",
    "imranr98/obtainium" to "GPL-3.0",
    "jay3-yy/bilipai" to "GPL-3.0",
    "localsend/localsend" to "Apache-2.0",
    "meilox/meilox" to "GPL-3.0",
    "mitschud/dirtyfrag" to "GPL-2.0",
    "pilipala9919/marcomovie" to "GPL-3.0",
    "ppy/osu" to "MIT",
    "predidit/kazumi" to "GPL-3.0",
    "qpst4/xgesture" to "AGPL-3.0",
    "rikkaapps/shizuku" to "Apache-2.0",
    "samolego/canta" to "LGPL-3.0",
    "theabhishekchandra/zerodroid" to "MIT",
    "tiann/idroid" to "GPL-3.0",
    "u0axuan/android-china-setup" to "MIT",
    "unpiloted0852/tagmacro" to "GPL-3.0",
    "xiaomengxinx/mygoolapk" to "Apache-2.0",
    "ximeiorg/xime" to "GPL-3.0",
    "lsposed/lsprivilege" to "GPL-3.0",
    "zhanghai/materialfiles" to "GPL-3.0",
    "zly2006/zhihu-plus-plus" to "AGPL-3.0",
)

@Composable
internal fun LicenseButton(app: CatalogApp, repo: String, live: String?, openUrl: (String) -> Unit) {
    val english = LocalEnglish.current
    fun label(zh: String, en: String) = if (english) en else zh
    val key = repo.lowercase()
    val id = when {
        key == "shiyi-0x7f/olib-mobile" -> "Olib"
        app.packageName == "org.fdroid.fdroid" -> "GPL-3.0-or-later"
        else -> live ?: offlineLicenses[key].orEmpty()
    }
    val name = when (id) {
        "Olib" -> label("MIT 附加条款", "MIT + additional terms")
        "", "NOASSERTION", "NONE" -> label("待核实", "Unverified")
        else -> id
    }
    var visible by rememberSaveable(app.homepage) { mutableStateOf(false) }
    val title = label("许可协议", "License") + " · " + name
    TextButton(onClick = { visible = true }) { Text(title) }
    if (!visible) return

    val summary = when (id) {
        "Olib" -> label("原文要求保留版权和许可声明，另注明仅限教育和个人使用。商用前请向作者确认授权。",
            "Keep copyright and permission notices. Additional terms specify educational and personal use only. Confirm commercial rights with the author.")
        "MIT" -> label("可商用和修改。复制或分发软件或其实质部分时须保留版权和许可声明。",
            "Commercial use and modification are allowed. Keep copyright and permission notices in copies or substantial portions.")
        "Apache-2.0" -> label("分发时附协议，保留适用声明及 NOTICE 内容，标明修改。协议不授予一般商标使用权。",
            "Include the license, retain applicable notices and NOTICE attribution, and mark changes. No general trademark rights are granted.")
        "GPL-2.0", "GPL-3.0", "GPL-3.0-or-later" -> label("允许商用。分发修改版须按适用的 GPL 授权并保留声明，分发二进制须按协议提供对应源码。",
            "Commercial use is allowed. Keep notices and license distributed derivatives under the applicable GPL. Provide corresponding source for binaries as required.")
        "AGPL-3.0" -> label("分发衍生版须遵守 AGPL 并按要求提供源码。修改版支持远程网络交互时，还须向交互用户提供获取对应源码的入口。",
            "Distribute derivatives under the AGPL with corresponding source as required. Modified network software must also offer source to remote users interacting with it.")
        "LGPL-3.0" -> label("分发修改后的库须按协议提供对应源码。分发组合程序时须允许用户替换或重新链接该库，并遵守相关声明要求。",
            "Provide source for distributed library changes. Preserve notices and allow replacement or relinking of the library in combined works.")
        else -> label("请查阅原项目的授权范围。公开下载本身不代表可修改、再分发或商用。",
            "Check the upstream terms. Public availability alone grants no right to modify, redistribute or use commercially.")
    }
    val url = when {
        id == "Olib" -> "https://github.com/shiyi-0x7f/olib-mobile/blob/main/LICENSE"
        app.packageName == "org.fdroid.fdroid" -> "https://f-droid.org/packages/org.fdroid.fdroid/"
        app.metadataOnly && id.isBlank() -> app.homepage
        repo.isNotBlank() -> "https://github.com/$repo#license-1"
        app.packageName == "mark.via.gp" -> app.readmeUrl
        else -> app.homepage
    }
    AlertDialog(onDismissRequest = { visible = false }, title = { Text(title) },
        text = { Text(summary + label("\n\n以原项目对应版本的许可原文为准。", "\n\nThe upstream terms for your version govern.")) },
        confirmButton = {
            TextButton(onClick = { openUrl(url) }) { Text(if (app.metadataOnly && id.isBlank()) label("查看项目资料", "View project metadata")
                else label("查看原项目声明", "View upstream terms")) }
        },
        dismissButton = { TextButton(onClick = { visible = false }) { Text(label("关闭", "Close")) } })
}
