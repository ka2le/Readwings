package dev.kalle.leaf

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.io.File

class PhoneDiscoveryTest {
    @Test fun discoversNestedCaseInsensitiveEpubsAndIgnoresPdfsAndProtectedAppDirectories() {
        val root = Files.createTempDirectory("leaf-discovery").toFile().canonicalFile
        try {
            File(root, "Books/Nested").mkdirs(); File(root, "Android/data/app").mkdirs(); File(root, "Android/obb/app").mkdirs()
            File(root, "Android/media/reader").mkdirs()
            listOf("Books/a.epub", "Books/Nested/b.EPUB", "Android/media/reader/c.epub", "Android/data/app/private.epub", "Android/obb/app/private.epub", "Books/manual.pdf").forEach { File(root, it).writeText("fixture") }
            val found = PhoneDiscovery.inventory(listOf(PhoneVolume("primary", root)))
            assertEquals(setOf("a.epub", "b.EPUB", "c.epub"), found.files.map { it.second.name }.toSet())
            assertEquals(stableId("com.android.externalstorage.documents:primary:Books/a.epub"),
                PhoneDiscovery.id(PhoneVolume("primary", root), File(root, "Books/a.epub")))
        } finally { root.deleteRecursively() }
    }
    @Test fun unavailableVolumesAndUnreadableBranchesPreservePreviousBooks() {
        val root = Files.createTempDirectory("leaf-discovery").toFile().canonicalFile
        try {
            val volume = PhoneVolume("primary", root)
            val inventory = PhoneInventory(emptyList(), listOf(volume), listOf(File(root, "Unavailable")))
            assertFalse(PhoneDiscovery.canReconcile(File(root, "Unavailable/a.epub").path, inventory))
            assertFalse(PhoneDiscovery.canReconcile(File(root.parentFile, "other-volume/a.epub").path, inventory))
            assertTrue(PhoneDiscovery.canReconcile(File(root, "Books/deleted.epub").path, inventory))
        } finally { root.deleteRecursively() }
    }
}
