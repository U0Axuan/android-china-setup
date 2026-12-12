package io.github.u0axuan.androidchinasetup

import java.util.concurrent.CancellationException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal class TransferControl {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private var paused = false
    private var cancelled = false

    fun pause(value: Boolean) = lock.withLock {
        paused = value
        changed.signalAll()
    }

    fun cancel() = lock.withLock {
        cancelled = true
        changed.signalAll()
    }

    fun checkpoint() = lock.withLock {
        while (paused && !cancelled) changed.await()
        if (cancelled) throw CancellationException("Download cancelled")
    }
}
