package com.dishanhai.rnec

import java.time.Duration
import kotlinx.coroutines.future.await

data class Span(val offset: Int, val bytes: Int)

typealias Command = Batch.Command

class BatchDsl internal constructor() {
    private val builder = Batch.builder()

    fun command(
        operation: Operation,
        input: Span,
        output: Span,
        parameter: Int = 0,
        after: Command? = null,
        parallel: Boolean = false,
    ): Command = builder.add(operation, input.offset, input.bytes, output.offset, output.bytes, parameter, after, parallel)

    internal fun build(): Batch = builder.build()
}

class NativeRuntime(
    options: NativeContext.Options = NativeContext.Options.defaults(),
) : AutoCloseable {
    val context: NativeContext = NativeContext.open(options)

    fun execute(operation: Operation, data: DirectBuffer, input: Span, output: Span, parameter: Int = 0): Int =
        context.execute(operation, data, input.offset, input.bytes, output.offset, output.bytes, parameter)

    fun batch(commands: BatchDsl.() -> Unit): Batch = BatchDsl().apply(commands).build()

    fun execute(batch: Batch, data: DirectBuffer): Batch.Result = context.execute(batch, data)

    suspend fun executeAsync(
        operation: Operation,
        input: DirectBuffer,
        span: Span,
        parameter: Int = 0,
        priority: Int = 0,
        timeout: Duration? = null,
        after: NativeTask? = null,
    ): DirectBuffer {
        // Cancellation can arrive after the future succeeds but before the coroutine receives
        // the buffer. A completion callback alone cannot tell whether the caller got ownership.
        val future = context.executeAsync(operation, input, span.offset, span.bytes, parameter, priority, timeout, after)
        try {
            return future.await()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            if (!future.cancel(false)) future.thenAccept { it.close() }
            throw cancelled
        }
    }

    override fun close() = context.close()
}
