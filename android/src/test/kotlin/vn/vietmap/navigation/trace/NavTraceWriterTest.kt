package vn.vietmap.navigation.trace

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NavTraceWriterTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun line(number: Int) = JsonObject().apply {
        addProperty("e", "fix")
        addProperty("n", number)
    }

    private fun waitFor(file: File, lines: Int) {
        val deadline = System.nanoTime() + 5_000_000_000
        while (file.readLines().size < lines && System.nanoTime() < deadline) Thread.sleep(20)
    }

    @Test
    fun writesOneJsonObjectPerLineInOrder() {
        val file = File(folder.root, "trip.jsonl")
        val writer = NavTraceWriter(file)
        repeat(500) { writer.write(line(it)) }
        writer.close()
        waitFor(file, 500)

        val numbers = file.readLines().map { JsonParser.parseString(it).asJsonObject["n"].asInt }
        assertEquals((0 until 500).toList(), numbers)
    }

    @Test
    fun linesReachTheFileWithoutClosing() {
        val file = File(folder.root, "trip.jsonl")
        val writer = NavTraceWriter(file)
        writer.write(line(1))
        waitFor(file, 1)

        assertEquals(1, file.readLines().size)
        writer.close()
    }

    @Test
    fun writingAfterCloseIsIgnored() {
        val file = File(folder.root, "trip.jsonl")
        val writer = NavTraceWriter(file)
        writer.close()
        writer.write(line(1))
        writer.close()

        Thread.sleep(100)
        assertTrue(file.readLines().isEmpty())
    }
}
