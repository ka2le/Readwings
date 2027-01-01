package dev.kalle.leaf

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract as Docs
import kotlinx.coroutines.*
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

// The same pinned Gemma 4 E2B LiteRT Community bundle as Sir Knote.
internal const val GEMMA_FILE = "gemma-4-E2B-it.litertlm"
private const val URL_E2B = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/2e12bfd869b2962984f97a1f2a26807316d534cc/$GEMMA_FILE?download=true"
private const val SIZE = 2588147712L
private const val SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"

internal suspend fun verifyGemmaStream(input: InputStream, output: OutputStream?, size: Long, hash: String,
    progress: (Float) -> Unit) {
    val bytes = ByteArray(256 * 1024)
    val digest = MessageDigest.getInstance("SHA-256")
    var written = 0L
    var reported = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(bytes)
        if (count < 0) break
        written += count
        check(written <= size) { "Unexpected model size." }
        digest.update(bytes, 0, count)
        output?.write(bytes, 0, count)
        if (written - reported >= 4 * 1024 * 1024 || written == size) {
            progress(written.toFloat() / size)
            reported = written
        }
    }
    check(written == size && digest.digest().joinToString("") { "%02x".format(it) } == hash) {
        "Gemma file verification failed."
    }
}

internal suspend fun verifySavedGemma(resolver: ContentResolver, uri: Uri, progress: (Float) -> Unit) =
    checkNotNull(resolver.openInputStream(uri)).use { verifyGemmaStream(it, null, SIZE, SHA256, progress) }

internal suspend fun downloadGemma(resolver: ContentResolver, folder: Uri, progress: (Float) -> Unit): Uri {
    val temp = checkNotNull(Docs.createDocument(resolver, folder, "application/octet-stream",
        ".readwing-gemma-${UUID.randomUUID()}.partial"))
    var published = false
    try {
        val connection = URL(URL_E2B).openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 30_000
        try {
            check(connection.responseCode == 200) { "Gemma HTTP ${connection.responseCode}" }
            connection.inputStream.use { input ->
                checkNotNull(resolver.openOutputStream(temp, "w")).use { out ->
                    verifyGemmaStream(input, out, SIZE, SHA256) { progress(it / 2) }
                }
            }
        } finally { connection.disconnect() }
        verifySavedGemma(resolver, temp) { progress(.5f + it / 2) }
        currentCoroutineContext().ensureActive()
        val model = checkNotNull(Docs.renameDocument(resolver, temp, GEMMA_FILE))
        published = true
        return model
    } finally {
        if (!published) runCatching { Docs.deleteDocument(resolver, temp) }
    }
}
