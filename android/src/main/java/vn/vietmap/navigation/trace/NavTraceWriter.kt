package vn.vietmap.navigation.trace

import com.google.gson.JsonObject
import java.io.BufferedWriter
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Appends one JSON object per line to [file] from its own thread, so recording never waits
 * on storage. Lines reach the file at most [FLUSH_MILLIS] after they are written: a killed
 * app loses that much and nothing before it.
 */
internal class NavTraceWriter(val file: File) {

    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "nav-trace").apply { isDaemon = true }
    }
    private val out: BufferedWriter = file.bufferedWriter()

    init {
        executor.scheduleWithFixedDelay(
            { runCatching { out.flush() } }, FLUSH_MILLIS, FLUSH_MILLIS, TimeUnit.MILLISECONDS,
        )
    }

    /** [line] must not change afterwards: it is turned into text on the writer thread. */
    fun write(line: JsonObject) {
        // A line after close() is dropped: the trip is over.
        runCatching {
            executor.execute {
                runCatching {
                    out.write(line.toString())
                    out.newLine()
                }
            }
        }
    }

    /** Writes what is queued, then closes the file. Returns at once. */
    fun close() {
        runCatching {
            executor.execute { runCatching { out.close() } }
            executor.shutdown()
        }
    }

    private companion object {
        const val FLUSH_MILLIS = 1_000L
    }
}
