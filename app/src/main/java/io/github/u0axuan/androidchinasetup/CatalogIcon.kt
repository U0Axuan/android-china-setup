package io.github.u0axuan.androidchinasetup

import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.SubcomposeAsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Suppress("DEPRECATION")
private fun readIcon(pm: PackageManager, id: String, path: String? = null): Bitmap? = try {
    val info = if (path == null) pm.getApplicationInfo(id, 0)
        else pm.getPackageArchiveInfo(path, 0)?.applicationInfo?.apply {
            sourceDir = path
            publicSourceDir = path
        }
    info?.takeIf { it.packageName == id && it.icon != 0 }?.loadIcon(pm)?.toBitmap(144, 144)
} catch (_: Exception) {
    // A package or a verified temporary file can disappear during scrolling.
    null
}

@Composable
internal fun CatalogIcon(app: CatalogApp, installed: String?, upstream: UpstreamInfo?) {
    val context = LocalContext.current.applicationContext
    val id = app.packageName
    val apk = DownloadTask.pending[app.catalogId]?.takeIf {
        app.catalogId.isNotBlank() && it.packageId == id
    }
    val remote = upstream?.takeIf { app.logoPath.isNotBlank() && it.logoPath == app.logoPath }
        ?.logo?.takeIf { it.isNotBlank() } ?: pinnedIcons[app.catalogId]
    key(id, installed, apk, remote) {
        var icon by remember { mutableStateOf<Bitmap?>(null) }
        var resolved by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (id.isNotBlank() && (installed != null || apk != null)) {
                icon = withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    installed?.let { readIcon(pm, id) } ?: apk?.let { readIcon(pm, id, it.file.path) }
                }
            }
            resolved = true
        }
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clearAndSetSemantics {},
            contentAlignment = Alignment.Center) {
            val bitmap = icon
            when {
                bitmap != null -> Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize())
                resolved && remote != null -> SubcomposeAsyncImage(
                    model = remote, contentDescription = null, modifier = Modifier.fillMaxSize(),
                    loading = { Initial(app.name) }, error = { Initial(app.name) })
                else -> Initial(app.name)
            }
        }
    }
}

@Composable
private fun Initial(name: String) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

// Reviewed upstream artwork, pinned by commit and scoped to the catalog edition.
private val pinnedIcons = mapOf(
    "ximeiorg/Xime" to "https://raw.githubusercontent.com/ximeiorg/Xime/64fe88377ce703f852bdf9ff3913c02cf14aee3b/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
    "huamurui/zhihu-minus-minus" to "https://raw.githubusercontent.com/huamurui/zhihu-minus-minus/6c5efefaaaf748f15f79d8d4e067424ec0d77ecd/src/assets/images/icon.png",
    "zly2006/zhihu-plus-plus:lite" to "https://raw.githubusercontent.com/zly2006/zhihu-plus-plus/4b4e9f5dcc73bf9c03a6d52f251099fc4c279857/app/src/main/ic_launcher-playstore.png",
    "qpst4/XGesture" to "https://raw.githubusercontent.com/qpst4/XGesture/5e70a8a35d994562b5cf86e3b7b5499c000f5d6b/fastlane/metadata/android/en-US/images/icon.png",
    "Unpiloted0852/TagMacro" to "https://raw.githubusercontent.com/Unpiloted0852/TagMacro/412918a78fec30affdd80fbed86ffe735ee83dc4/fastlane/metadata/android/en-US/images/icon.png",
    "ccch1mneyyy/dsh-Go" to "https://raw.githubusercontent.com/ccch1mneyyy/dsh-Go/f6dbab98f6a23d44de8175598e0d69d5353ae002/app/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "jay3-yy/BiliPai" to "https://raw.githubusercontent.com/jay3-yy/BiliPai/a6fabf8509623dae3eb2d5407bb831f4ceac55f0/app/src/main/ic_launcher-playstore.png",
    "ppy/osu" to "https://raw.githubusercontent.com/ppy/osu/599445bf1526c71d69cc17f214eac9d1536f9942/osu.Android/Resources/mipmap-xxxhdpi/ic_launcher.png",
    "Droid-Deck/DroidDeck" to "https://raw.githubusercontent.com/Droid-Deck/DroidDeck/d8cdb722ec273d931ba338b70a12264b53a23f00/app/src/main/res/drawable-nodpi/logo.png",
    "Pilipala9919/MarcoMovie" to "https://raw.githubusercontent.com/Pilipala9919/MarcoMovie/178cc435b49ee78456f15d1a76dfade988c78efb/android-mobile/src/main/res/mipmap-xxxhdpi/mm_launcher.png",
    "MeiloX/MeiloX" to "https://raw.githubusercontent.com/MeiloX/MeiloX/9845115b2c5cae5232c2f1a451cd8ebc5cedf2cd/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
    "feeluown/FuoEvolve" to "https://raw.githubusercontent.com/feeluown/FuoEvolve/1e605dff21fb897ab743f661917ea95503922246/androidApp/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "chen08209/FlClash" to "https://raw.githubusercontent.com/concord-net/FlClash/dc3f620159197a3bfeb99f6d70185266d314de42/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
    "localsend/localsend" to "https://raw.githubusercontent.com/localsend/localsend/c9c3e3fc01fbf96a835838b067a30f51787344bc/app/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "ImranR98/Obtainium" to "https://raw.githubusercontent.com/ImranR98/Obtainium/649b0d8e51e1b71deeea1f8c1cc58dc3b91d5022/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "zhanghai/MaterialFiles" to "https://raw.githubusercontent.com/zhanghai/MaterialFiles/93c333960aa897836ba3f215a19d0cb0de494db1/app/src/main/res/mipmap-xxxhdpi/launcher_icon.png",
    "RikkaApps/Shizuku" to "https://raw.githubusercontent.com/RikkaApps/Shizuku/b844bc491f1790c72328e1a8e5b2349f8978f0ea/manager/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "samolego/Canta" to "https://raw.githubusercontent.com/samolego/Canta/bbebcda963ac0eb416ef37c89038612317f5c12f/androidApp/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "XiaoMengXinX/MyGoolApk" to "https://raw.githubusercontent.com/XiaoMengXinX/MyGoolApk/72a056f82fc4bea26d1ef6f53969f4c938d4eb13/assets/Icon.png",
    "shiyi-0x7f/olib-mobile" to "https://raw.githubusercontent.com/shiyi-0x7f/olib-mobile/1fe0d2283e04c919887adedf5afc73009e094b64/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "Predidit/Kazumi" to "https://raw.githubusercontent.com/Predidit/Kazumi/ac7ccfc8e99090777558fad909fd1528da692893/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "theabhishekchandra/ZeroDroid" to "https://raw.githubusercontent.com/theabhishekchandra/ZeroDroid/70bb5e964f3f71920b2b5dd0b9c1050c5e479f2c/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
    "Aliothmoon/MAA-Meow" to "https://raw.githubusercontent.com/Aliothmoon/MAA-Meow/72d232b5e46b2428c953f64d1fce6ec292dd2547/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp",
)
