package io.github.u0axuan.androidchinasetup

import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun NetworkOptions.connectionProxy(): Proxy {
    if (!proxyEnabled) return Proxy.NO_PROXY
    require(proxyHost.isNotBlank() && proxyPort in 1..65535) { "请填写有效的代理地址和端口" }
    val type = if (proxyType == "SOCKS5") Proxy.Type.SOCKS else Proxy.Type.HTTP
    return Proxy(type, InetSocketAddress(proxyHost, proxyPort))
}

// Give the richer API response a head start. Slow or failed calls must not block the web route.
// A backup must independently authenticate its payload before returning.
internal fun <T : Any> officialLookup(api: () -> T, web: () -> T, delayMs: Long = 1200, backup: (() -> T)? = null): T {
    val pool = Executors.newFixedThreadPool(if (backup == null) 2 else 3)
    val queue = ExecutorCompletionService<Pair<String, Result<T>>>(pool)
    try {
        queue.submit { "GitHub API" to runCatching(api) }
        val first = queue.poll(delayMs, TimeUnit.MILLISECONDS)?.get()
        first?.second?.getOrNull()?.let { return it }
        queue.submit { "官方发布页" to runCatching(web) }
        if (backup != null) queue.submit { "签名清单" to runCatching(backup) }
        val errors = mutableListOf<String>()
        if (first != null) errors += "GitHub API：${first.second.exceptionOrNull()?.message}"
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        repeat((if (first == null) 2 else 1) + (if (backup == null) 0 else 1)) {
            val (source, result) = queue.poll((end - System.nanoTime()).coerceAtLeast(0L), TimeUnit.NANOSECONDS)
                ?.get() ?: error((errors + "查询发布信息超时").joinToString("；"))
            result.getOrNull()?.let { return it }
            errors += "$source：${result.exceptionOrNull()?.message}"
        }
        error(errors.joinToString("；"))
    } finally {
        pool.shutdownNow()
    }
}
