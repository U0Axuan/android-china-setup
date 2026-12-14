package io.github.u0axuan.androidchinasetup

import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    private fun app(name: String, category: String, risk: String = "", repo: String = "owner/repo",
                    mode: String = "auto"): CatalogApp = CatalogApp(
        name=name, category=category, summary="一句话简介", readmeSnapshot="README 摘要",
        homepage="https://github.com/owner/repo",
        readmeUrl="https://github.com/owner/repo#readme",
        repository=repo, risk=risk, downloadMode=mode
    )

    @Test fun keepsDeclaredCategoryOrder() {
        val apps = listOf(
            app("DroidDeck","游戏与影音"),
            app("KSuRoot","高级与 Root",risk="high"),
            app("Via","日常与效率"),
            app("osu!","游戏与影音")
        )
        val groups = Catalog.grouped(apps)
        assertEquals(listOf("日常与效率","游戏与影音","高级与 Root"),
            groups.map { it.first })
        assertEquals(listOf("DroidDeck","osu!"),groups[1].second.map { it.name })
    }

    @Test fun highRiskAndExternalProjectsHaveNoDirectInstallerAction() {
        assertFalse(app("DirtyFrag","高级与 Root",risk="high").canDownload)
        assertFalse(app("KSuRoot","高级与 Root",risk="high").canDownload)
        assertFalse(app("Via","日常与效率",mode="external").canDownload)
        assertTrue(app("osu!","游戏与影音").canDownload)
    }

    @Test fun unnamedUnknownCategoryIsStillAccessible() {
        val grouped = Catalog.grouped(listOf(app("X","其他")))
        assertEquals("其他",grouped.single().first)
    }

    private fun jsonApp(name: String = "Spotube"): org.json.JSONObject =
        org.json.JSONObject()
            .put("name", name)
            .put("category", "游戏与影音")
            .put("summary", "开源音乐播放")
            .put("readmeSnapshot", "官方项目 README 摘要")
            .put("homepage", "https://github.com/team-spotube/spotube")
            .put("readmeUrl", "https://github.com/team-spotube/spotube#readme")
            .put("repository", "team-spotube/spotube")
            .put("preferredApkRegex", "^Spotube-android-all-arch\\.apk$")

    @Test fun validExternalCatalogCanBeParsed() {
        val data = org.json.JSONArray()
            .put(jsonApp())
            .put(jsonApp("Canta")
                .put("category", "系统与调试")
                .put("repository", "samolego/Canta")
                .put("risk", "caution"))
        val result = Catalog.parse(data.toString())
        assertEquals(2, result.size)
        assertTrue(result[0].canDownload)
        assertTrue(result[1].canDownload)
    }

    @Test fun rejectsUntrustedCatalogUrlsAndDuplicates() {
        val app = jsonApp()
        app.put("homepage", "http://localhost/private")
        val invalid = org.json.JSONArray().put(app)
        try {
            Catalog.parse(invalid.toString())
            fail("HTTP URLs must be rejected")
        } catch (_: IllegalArgumentException) { }
        val duplicated = org.json.JSONArray().put(jsonApp()).put(jsonApp())
        try {
            Catalog.parse(duplicated.toString())
            fail("Duplicate names must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun highRiskEntriesCannotTurnIntoDirectDownloads() {
        val app = jsonApp("KSuRoot").put("risk", "high")
        try {
            Catalog.parse(org.json.JSONArray().put(app).toString())
            fail("High-risk APK download must be disallowed")
        } catch (_: IllegalArgumentException) { }
        app.put("downloadMode", "external")
        val result = Catalog.parse(org.json.JSONArray().put(app).toString())
        assertFalse(result.single().canDownload)
    }

    @Test fun variantsOfOneUpstreamUseDifferentIdentitiesAndAssets() {
        val lite = jsonApp("知乎++ Lite").put("repository", "zhihu-plus/android")
            .put("edition", "lite").put("packageName", "com.github.zhihuplus.lite")
            .put("preferredApkRegex", "").put("apkAssetName", "zhihu++-lite.apk")
        val full = jsonApp("知乎++ 完整版").put("repository", "zhihu-plus/android")
            .put("edition", "full").put("packageName", "com.github.zhihuplus")
            .put("preferredApkRegex", "").put("apkAssetName", "zhihu++-full.apk")
        val legacy = jsonApp("知乎++").put("repository", "zhihu-plus/android")
        val all = org.json.JSONArray().put(lite).put(full).put(legacy)
        val apps = Catalog.parse(all.toString())
        assertEquals(listOf("zhihu-plus/android:lite", "zhihu-plus/android:full"), apps.map { it.catalogId })
        assertTrue(Regex(apps[0].apkSelector).matches("zhihu++-lite.apk"))
        assertFalse(Regex(apps[0].apkSelector).matches("zhihu++-full.apk"))
        lite.put("delistedReason", "Upstream retired Lite")
        assertEquals("zhihu-plus/android:full", Catalog.parse(all.toString()).single().catalogId)
        lite.put("apkAssetName", "zhihu++-full.apk")
        assertThrows(IllegalArgumentException::class.java) { Catalog.parse(all.toString()) }
    }
}
