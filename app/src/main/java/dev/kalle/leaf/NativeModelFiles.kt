package dev.kalle.leaf

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.bytedance.android.bytehook.ByteHook
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

/** Same scoped adapter as Sir Knote and LEGO Robot. A link provides metadata, while LiteRT
 * reads through fresh authorized descriptors, even when /proc/self/fd cannot be reopened. */
internal object NativeModelFiles {
    private class Source(val resolver: ContentResolver, val uri: Uri) {
        fun open(): ParcelFileDescriptor {
            val fd = resolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException()
            try {
                require(fd.statSize >= 8) { "Choose a complete, local model file." }
                Os.lseek(fd.fileDescriptor, 0, OsConstants.SEEK_SET)
                return fd
            } catch (e: Exception) {
                fd.close()
                throw e
            }
        }
    }

    private val sources = ConcurrentHashMap<String, Source>()
    private val prepared by lazy {
        Class.forName("com.google.ai.edge.litertlm.LiteRtLmJni")
        check(ByteHook.init(ByteHook.ConfigBuilder().setMode(ByteHook.Mode.MANUAL).build()) == 0)
        System.loadLibrary("readwing_model_files")
        check(initialize() == 0 && attach("liblitertlm_jni.so") == 0) { "Cannot enable scoped LiteRT model reads." }
    }

    suspend fun <T> withFile(resolver: ContentResolver, cache: File, uri: Uri, use: suspend (String) -> T): T {
        val source = Source(resolver, uri)
        source.open().use { descriptor ->
            val signature = ByteArray(8)
            require(Os.pread(descriptor.fileDescriptor, signature, 0, 8, 0) == 8 &&
                signature.decodeToString() == "LITERTLM") { "Expected a LiteRT-LM bundle." }
            gemmaStep(GemmaProblem.RUNTIME) { prepared }
            val path = File(cache, "gemma-${java.util.UUID.randomUUID()}.litertlm")
            Os.symlink("/proc/self/fd/${descriptor.fd}", path.absolutePath)
            sources[path.absolutePath] = source
            try {
                return use(path.absolutePath)
            } finally {
                sources.remove(path.absolutePath)
                path.delete()
            }
        }
    }

    @JvmStatic fun openForNative(path: String): Int {
        val source = sources[path] ?: return -2 // Ordinary runtime file
        return try { source.open().use { it.detachFd() } } catch (_: Exception) { -1 }
    }

    private external fun initialize(): Int
    private external fun attach(module: String): Int
}
