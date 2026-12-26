package com.yagay.ysuite.plugins

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Bounded, constant-memory transfer. The caller owns both streams and document cleanup. */
internal object SuiteFilesTransfer {
    const val MAX_BYTES = 1024L * 1024L * 1024L
    class LimitExceeded : IOException()
    class Stopped : IOException()

    fun copy(
        input: InputStream,
        output: OutputStream,
        limit: Long = MAX_BYTES,
        shouldContinue: () -> Boolean,
        progress: (Long) -> Unit,
    ): Long {
        require(limit >= 0L)
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        while (true) {
            if (!shouldContinue()) throw Stopped()
            var count = input.read(buffer)
            if (count < 0) return copied
            if (count == 0) {
                // A buggy document provider can return zero; avoid an unbounded busy loop.
                val byte = input.read()
                if (byte < 0) return copied
                buffer[0] = byte.toByte()
                count = 1
            }
            if (count > limit - copied) throw LimitExceeded()
            if (!shouldContinue()) throw Stopped()
            output.write(buffer, 0, count)
            copied += count
            progress(copied)
        }
    }
}
