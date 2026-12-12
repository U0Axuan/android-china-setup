package io.github.u0axuan.androidchinasetup

import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferControlTest {
    @Test fun aPausedWorkerCanResumeOrCancel() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            for (cancel in listOf(false, true)) {
                val control = TransferControl().apply { pause(true) }
                val entered = CountDownLatch(1)
                val result = pool.submit<Boolean> {
                    entered.countDown()
                    try {
                        control.checkpoint()
                        false
                    } catch (_: CancellationException) { true }
                }
                assertTrue(entered.await(2, TimeUnit.SECONDS))
                assertFalse(result.isDone)
                if (cancel) control.cancel() else control.pause(false)
                if (cancel) assertTrue(result.get(2, TimeUnit.SECONDS))
                else assertFalse(result.get(2, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdownNow()
        }
    }
}
