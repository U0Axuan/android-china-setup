package io.github.u0axuan.androidchinasetup

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PartialResponseTest {
    @Test fun onlyAcceptsTheExpectedRemainder() {
        assertEquals(300L, PartialResponse.acceptRange("bytes 100-299/300", "\"abc\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 0-299/300", "\"abc\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 100-199/300", "\"abc\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 100-299/300", "\"new\"", "\"abc\"", 100, 300))
        assertNull(PartialResponse.acceptRange("bytes 100-299/300", null, null, 100, 400))
        assertNull(PartialResponse.strongTag("W/\"abc\""))
    }

    @Test fun islandProgressUsesBothOfficialLayoutsAndOrdinaryNotificationFallback() {
        val body = JSONObject(DownloadIsland.payload("Material Files", "正在下载", 57)).getJSONObject("param_v2")
        val island = body.getJSONObject("param_island")
        assertEquals("download", body.getString("business"))
        assertFalse(body.getBoolean("filterWhenNoPermission"))
        assertEquals("57%", island.getJSONObject("bigIslandArea").getJSONObject("textInfo").getString("title"))
        assertEquals(57, island.getJSONObject("smallIslandArea").getJSONObject("combinePicInfo")
            .getJSONObject("progressInfo").getInt("progress"))
        val unknown = JSONObject(DownloadIsland.payload("Material Files", "准备下载", null))
            .getJSONObject("param_v2")
        assertFalse(unknown.has("progressInfo"))
        assertTrue(unknown.getJSONObject("param_island").getJSONObject("smallIslandArea").has("picInfo"))
    }
}
