package dev.kalle.leaf

import androidx.compose.runtime.saveable.SaverScope
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class MetadataExportTest {
    @Test fun failedCloseRestoresFilenameAndErrorThenExplicitRetryWritesOnce() {
        val raw = """{"books":["fixture"]}"""
        val failed = MetadataExport().write("My books.json", { raw }) {
            object : ByteArrayOutputStream() {
                override fun close() { throw IOException("Destination full") }
            }
        }
        val scope = SaverScope { true }
        val saved = with(MetadataExport.Saver) { scope.save(failed) }!!
        val restored = MetadataExport.Saver.restore(saved)!!
        assertEquals("Destination full", restored.error)
        assertEquals("My books.json", restored.filename)
        val output = ByteArrayOutputStream()
        var opens = 0
        val success = restored.write(null, { raw }) { opens++; output }
        assertNull(success.error)
        assertEquals(1, opens)
        assertEquals(raw, output.toString("UTF-8"))
    }
}
