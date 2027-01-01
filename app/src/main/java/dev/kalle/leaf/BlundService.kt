package dev.kalle.leaf

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.widget.FrameLayout
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

/** The normal reader and a cold start from Blund use the same publication, voice and transport. */
internal fun Audiobook.playFromLibrary(context: Context, library: Library, book: Book) {
    if (state.value.active && state.value.bookId == book.id) {
        if (state.value.paused) resume()
        return
    }
    val app = context.applicationContext
    start(library.readingBook(book), { SavedSpeechSource(app, book) }, library.narrationStart(book)) {
        library.saveNarratedPassage(book, it)
    }
}

/** Open under the audiobook's foreground lifetime, including when there is no reader Activity. */
private class SavedSpeechSource(private val context: Context, private val book: Book) : SpeechSource {
    private var delegate: SpeechSource? = null
    private var temporary: File? = null

    override suspend fun next(cursor: SpeechCursor): SpeechChunk? {
        if (delegate == null) {
            delegate = if (book.format == "epub") {
                val epub = withContext(Dispatchers.IO) { Epub.open(context, book) }
                EpubSpeechSource(context, epub, FrameLayout(context))
            } else {
                val target = withContext(Dispatchers.IO) {
                    val file = File.createTempFile("narration", ".pdf", context.cacheDir)
                    temporary = file
                    checkNotNull(context.contentResolver.openInputStream(Uri.parse(book.uri))).use { input ->
                        file.outputStream().use { input.copyTo(it) }
                    }
                    file
                }
                PdfSpeechSource(target)
            }
        }
        return delegate!!.next(cursor)
    }

    override fun close() { delegate?.close(); temporary?.delete() }
}

class BlundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val link = BlundLink(this, ::command)
    private val audio by lazy { Audiobook.get(this) }
    private val models by lazy { AudioModels.get(this) }
    private var opening: Job? = null
    private var book: Book? = null
    private var observer: Job? = null
    private val preferences by lazy { getSharedPreferences("leaf-state", MODE_PRIVATE) }
    private val selection = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "last-read") loadBook(play = false)
    }

    override fun onBind(intent: Intent): IBinder? = if (intent.action == BLUND_LINK) link.binder else null

    private fun command(action: String, data: Bundle) {
        when (action) {
            "connect" -> {
                AppLanguage.load(this)
                preferences.registerOnSharedPreferenceChangeListener(selection)
                observer?.cancel()
                observer = scope.launch {
                    combine(audio.controls, models.state.map { it.ready }.distinctUntilChanged()) { state, _ -> state }
                        .collect { publish() }
                }
                loadBook(play = false)
            }
            "play" -> if (audio.state.value.active && !audio.state.value.paused) {
                publish()
            } else loadBook(play = true)
            "pause" -> { opening?.cancel(); audio.pause(); publish() }
            "skip" -> audio.seek((data.getLong("value") / 1000).toInt())
            "gain" -> audio.sleepGain(data.getFloat("gain", 1f))
            "close" -> {
                preferences.unregisterOnSharedPreferenceChangeListener(selection)
                opening?.cancel(); observer?.cancel(); audio.sleepGain(1f)
            }
        }
    }

    private fun loadBook(play: Boolean) {
        opening?.cancel()
        opening = scope.launch {
            val library = withContext(Dispatchers.IO) { Library(applicationContext) }
            val id = library.lastBook ?: library.lastRead ?: library.currentBook
            book = library.books.firstOrNull { it.id == id && it.id !in library.shelves.layout.removed }
                ?.let(library::readingBook)
            val active = audio.state.value
            if (play && models.state.value.ready && (!active.active || active.paused)) {
                if (active.active && (book == null || book?.id == active.bookId)) audio.resume()
                else book?.let { audio.playFromLibrary(applicationContext, library, it) }
            }
            publish()
        }
    }

    private fun publish() {
        val state = audio.state.value
        val title = state.title.takeIf { state.active && (!state.paused || book == null) } ?: book?.title
        link.publish(Bundle().apply {
            putString("title", title)
            putBoolean("requested", state.active && !state.paused)
            putBoolean("playing", state.active && !state.paused && !state.preparing)
            putString("problem", when {
                state.error != null -> state.error.messageText()
                !state.active && book == null -> "Choose a book in Readwings".ui()
                !models.state.value.ready -> "Choose a voice and model in Readwings".ui()
                state.paused -> state.message?.messageText()
                else -> null
            })
        })
    }

    override fun onUnbind(intent: Intent): Boolean { link.close(); return false }
    override fun onDestroy() { link.close(); scope.cancel(); super.onDestroy() }
}
