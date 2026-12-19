package io.github.u0axuan.androidchinasetup

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogSearchTest {
    private val lite = CatalogApp("Goofish Lite", "日常与效率", "闲鱼客户端", "", "", "",
        repository = "U0Axuan/goofish-lite", packageName = "io.github.u0axuan.goofishlite")
    private val full = lite.copy(name = "Full", packageName = "other", edition = "full")
    private val external = lite.copy(name = "Site", packageName = "", repository = "")
    private val apps = listOf(lite, full, external)
    private fun search(q: String, filter: CatalogFilter = CatalogFilter.ALL) =
        searchCatalog(apps, q, filter, setOf(lite.packageName, ""), setOf(full.catalogId, ""))

    @Test fun matchesMultipleFieldsWithoutCaseOrWhitespaceSensitivity() {
        assertEquals(listOf(lite), search("  IO.GITHUB   闲鱼 u0axuan/ "))
        assertEquals(apps, search("  "))
        assertEquals(apps, search("效率"))
        assertEquals(emptyList<CatalogApp>(), search("unknown"))
    }

    @Test fun filtersRespectPackageAndEdition() {
        assertEquals(listOf(lite), search("", CatalogFilter.INSTALLED))
        assertEquals(listOf(full), search("闲鱼", CatalogFilter.UPDATES))
        assertEquals(emptyList<CatalogApp>(), search("io.github", CatalogFilter.UPDATES))
    }
}
