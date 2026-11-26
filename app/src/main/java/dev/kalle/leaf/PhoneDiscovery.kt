package dev.kalle.leaf

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File

data class PhoneVolume(val id: String, val directory: File)
data class PhoneInventory(val files: List<Pair<PhoneVolume, File>>, val volumes: List<PhoneVolume>, val unreadable: List<File>)

object PhoneDiscovery {
    fun hasAccess(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun volumes(context: Context): List<PhoneVolume> {
        val storage = context.getSystemService(StorageManager::class.java)
        val mounted = if (Build.VERSION.SDK_INT >= 30) storage.storageVolumes.mapNotNull { volume ->
            if (volume.state != Environment.MEDIA_MOUNTED && volume.state != Environment.MEDIA_MOUNTED_READ_ONLY) null
            else volume.directory?.let { PhoneVolume(if (volume.isPrimary) "primary" else volume.uuid ?: it.name, it.canonicalFile) }
        } else context.getExternalFilesDirs(null).filterNotNull().map { own ->
            val root = File(own.path.substringBefore("/Android/")).canonicalFile
            PhoneVolume(if (root == Environment.getExternalStorageDirectory().canonicalFile) "primary" else root.name, root)
        }
        return mounted.distinctBy { it.directory.path }
    }

    /** Shared storage only. No file contents are changed; inaccessible branches remain recorded. */
    fun inventory(volumes: List<PhoneVolume>, tick: (Int) -> Unit = {}): PhoneInventory {
        val found = mutableListOf<Pair<PhoneVolume, File>>()
        val unreadable = mutableListOf<File>()
        val visited = hashSetOf<String>()
        volumes.forEach { volume ->
            val pending = ArrayDeque<File>(); pending.add(volume.directory)
            while (pending.isNotEmpty()) {
                val dir = pending.removeLast()
                val canonical = runCatching { dir.canonicalFile }.getOrNull() ?: continue
                if (!canonical.toPath().startsWith(volume.directory.toPath()) || !visited.add(canonical.path)) continue
                val relative = canonical.relativeTo(volume.directory).invariantSeparatorsPath
                if (relative == "Android/data" || relative == "Android/obb" || relative.startsWith("Android/data/") || relative.startsWith("Android/obb/")) continue
                val children = canonical.listFiles()
                if (children == null) { unreadable += canonical; continue }
                children.forEachIndexed { index, child ->
                    if (child.isDirectory) pending.add(child)
                    else if (child.extension.equals("epub", true) && child.isFile) {
                        if (child.canRead()) found += volume to child else unreadable += child
                    }
                    if (index % 128 == 0) tick(found.size)
                }
                tick(found.size)
            }
        }
        return PhoneInventory(found.distinctBy { it.second.canonicalPath }, volumes, unreadable)
    }

    // The same id as SAF's external-storage document provider, so switching import paths keeps progress/tags.
    fun id(volume: PhoneVolume, file: File): String = stableId("com.android.externalstorage.documents:${volume.id}:${file.relativeTo(volume.directory).invariantSeparatorsPath}")
    fun canReconcile(path: String, inventory: PhoneInventory): Boolean {
        if (path.isBlank()) return false
        val file = File(path).toPath()
        return inventory.volumes.any { file.startsWith(it.directory.toPath()) } &&
            inventory.unreadable.none { file.startsWith(it.toPath()) }
    }
}
