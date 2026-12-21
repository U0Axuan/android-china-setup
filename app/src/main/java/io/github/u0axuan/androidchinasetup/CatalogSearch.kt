package io.github.u0axuan.androidchinasetup

internal enum class CatalogFilter(val zh: String, val en: String) {
    ALL("全部", "All"), INSTALLED("已安装", "Installed"), UPDATES("可更新", "Updates")
}

internal fun searchCatalog(
    apps: List<CatalogApp>, query: String, filter: CatalogFilter,
    installed: Set<String>, updates: Set<String>
): List<CatalogApp> {
    val terms = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    return apps.filter { app ->
        val eligible = when (filter) {
            CatalogFilter.ALL -> true
            CatalogFilter.INSTALLED -> app.packageName.isNotBlank() && app.packageName in installed
            CatalogFilter.UPDATES -> app.canDownload && app.catalogId.isNotBlank() && app.catalogId in updates
        }
        eligible && terms.all { term ->
            app.name.contains(term, true) || app.packageName.contains(term, true) ||
                app.statsSource.contains(term, true) || app.summary.contains(term, true) ||
                app.category.contains(term, true)
        }
    }
}
