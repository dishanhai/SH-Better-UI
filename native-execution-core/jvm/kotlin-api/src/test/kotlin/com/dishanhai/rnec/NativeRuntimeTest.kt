package com.dishanhai.rnec

import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NativeRuntimeTest {
    @Test
    fun generatedBatchAndSuspendShareTheJavaContract() = runBlocking {
        NativeRuntime().use { runtime ->
            DirectBuffer.allocate(12).use { data ->
                data.putInt(0, 21)
                val plan = runtime.batch {
                    val first = addI32(Span(0, 4), Span(4, 4), 2)
                    addI32(Span(4, 4), Span(8, 4), 4, after = first)
                }
                assertTrue(runtime.execute(plan, data).isOk)
                assertEquals(27, data.getInt(8))
                runtime.executeAsync(Operation.ADD_I32, data, Span(8, 4), 1).use {
                    assertEquals(28, it.getInt(0))
                }
                val failure = assertFailsWith<NativeException> {
                    runtime.executeAsync(Operation.ADD_I32, data, Span(0, 4), timeout = Duration.ZERO)
                }
                assertEquals(Status.DEADLINE, failure.status())
            }
        }
    }

    @Test
    fun cancelledAwaitReleasesTheNativeTask() = runBlocking {
        val options = NativeContext.Options(1, 2, 64 * 1024 * 1024, true)
        NativeRuntime(options).use { runtime ->
            DirectBuffer.allocate(24 * 1024 * 1024).use { input ->
                val resumed = AtomicInteger()
                val job = launch(start = CoroutineStart.UNDISPATCHED) {
                    runtime.executeAsync(Operation.HASH64, input, Span(0, input.capacity())).use {
                        resumed.incrementAndGet()
                    }
                }
                job.cancelAndJoin()
                assertEquals(0, resumed.get())
                for (attempt in 0 until 100) {
                    if (runtime.context.metrics().liveHandles() == 0L) break
                    kotlinx.coroutines.delay(1)
                }
                assertEquals(0, runtime.context.metrics().liveHandles())
            }
        }
    }
}
