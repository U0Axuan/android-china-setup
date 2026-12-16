package io.github.u0axuan.androidchinasetup

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import org.json.JSONObject

/** HyperOS client-side focus notification. Other Android builds ignore the extras. */
internal object DownloadIsland {
    private const val PICTURE = "miui.focus.pic_download"

    fun attach(context: Context, notification: Notification, title: String, status: String, progress: Int?) {
        notification.extras.putBundle("miui.focus.pics", Bundle().apply {
            putParcelable(PICTURE, Icon.createWithResource(context, R.drawable.ic_download_notification))
        })
        notification.extras.putString("miui.focus.param", payload(title, status, progress))
    }

    fun payload(title: String, status: String, progress: Int?): String {
        val summary = progress?.let { "$it%" } ?: status
        val icon = JSONObject().put("type", 1).put("pic", PICTURE)
        val big = JSONObject().put("imageTextInfoLeft", JSONObject().put("type", 1).put("picInfo", icon))
            .put("textInfo", JSONObject().put("title", summary))
        val small = JSONObject()
        val body = JSONObject()
            .put("protocol", 1)
            .put("business", "download")
            .put("updatable", true)
            .put("islandFirstFloat", false)
            .put("enableFloat", false)
            .put("filterWhenNoPermission", false)
            .put("ticker", summary)
            .put("tickerPic", PICTURE)
            .put("baseInfo", JSONObject().put("type", 1).put("title", title).put("content", status))
        if (progress == null) {
            small.put("picInfo", icon)
        } else {
            val bar = JSONObject().put("progress", progress)
            small.put("combinePicInfo", JSONObject().put("picInfo", icon).put("progressInfo", bar))
            body.put("progressInfo", bar)
        }
        body.put("param_island", JSONObject().put("bigIslandArea", big).put("smallIslandArea", small))
        return JSONObject().put("param_v2", body).toString()
    }
}
