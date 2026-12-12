package dev.kalle.leaf

import androidx.compose.runtime.saveable.listSaver
import java.io.OutputStream

internal data class MetadataExport(val filename: String = "readwing-collection.json", val error: String? = null) {
    fun write(name: String?, metadata: () -> String, open: () -> OutputStream?): MetadataExport {
        val destination = name?.takeIf { it.isNotBlank() } ?: filename
        return try {
            val json = metadata()
            val stream = open() ?: error("The selected file could not be written.")
            stream.bufferedWriter().use { it.write(json) }
            MetadataExport(destination)
        } catch (failure: Exception) {
            MetadataExport(destination, failure.localizedMessage ?: "Could not write collection JSON.")
        }
    }

    companion object {
        val Saver = listSaver<MetadataExport, String>(
            save = { listOfNotNull(it.filename, it.error) },
            restore = { MetadataExport(it.first(), it.getOrNull(1)) }
        )
    }
}
