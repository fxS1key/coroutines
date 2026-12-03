package lab.fixed

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Collections

data class FileEntry(val path: String, val lines: Int)
data class Page(val files: List<FileEntry>, val next: Int?)

enum class Status { IDLE, RUNNING, DONE, ERROR, CANCELLED }
data class ImportProgress(
    val status: Status = Status.IDLE,
    val files: Int = 0,
    val lines: Long = 0,
    val failedPage: Int? = null,
)

class PageClient(
    private val pages: Map<Int, Page> = mapOf(
        1 to Page(listOf(FileEntry("README.md", 30), FileEntry("src/Main.kt", 12)), 2),
        2 to Page(listOf(FileEntry("src/Parser.kt", 7), FileEntry("logo.svg", 40), FileEntry("src/Report.kt", 5)), 3),
        3 to Page(listOf(FileEntry("src/Cache.kt", 9), FileEntry("notes.txt", 4)), null),
    ),
) {
    val requestedPages: MutableList<Int> = Collections.synchronizedList(mutableListOf())

    @Volatile var failPage: Int? = null
    @Volatile var pausePage: Int? = null
    val requestStarted = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()

    suspend fun loadPage(number: Int): Page {
        requestedPages += number
        if (number == failPage) throw java.io.IOException("page $number failed")
        if (number == pausePage) {
            requestStarted.complete(Unit)
            release.await()
        }
        return pages.getValue(number)
    }
}

class Import(
    private val client: PageClient,
    private val extension: String,
    private val limit: Int,
) {
    init { require(limit > 0) }

    private val _progress = MutableStateFlow(ImportProgress())
    val progress: StateFlow<ImportProgress> = _progress

    private var indexer = Indexer()
    @Volatile private var currentPage = 0

    fun files(): Flow<FileEntry> = fileFlow(1, limit)

    private fun fileFlow(fromPage: Int, count: Int): Flow<FileEntry> = flow {
        var next: Int? = fromPage
        while (next != null) {
            currentPage = next
            val page = client.loadPage(next)
            page.files.forEach { emit(it) }
            next = page.next
        }
    }.filter { it.path.substringAfterLast('.') == extension }.take(count)

    fun start(scope: CoroutineScope): Job {
        indexer = Indexer()
        _progress.value = ImportProgress()
        return scope.launch { run(1, limit) }
    }

    fun resume(scope: CoroutineScope): Job {
        val page = checkNotNull(_progress.value.failedPage) { "nothing to resume" }
        return scope.launch { run(page, limit - _progress.value.files) }
    }

    private suspend fun run(fromPage: Int, count: Int) {
        _progress.update { it.copy(status = Status.RUNNING, failedPage = null) }
        try {
            fileFlow(fromPage, count).collect { file ->
                indexer.record(file.path, file.lines)
                val s = indexer.snapshot()
                _progress.value = ImportProgress(Status.RUNNING, s.filesByExtension.values.sum(), s.totalLines)
            }
            _progress.update { it.copy(status = Status.DONE) }
        } catch (e: CancellationException) {
            _progress.update { it.copy(status = Status.CANCELLED) }
            throw e                                   // отмена должна дойти до вызывающего кода
        } catch (e: Exception) {
            _progress.update { it.copy(status = Status.ERROR, failedPage = currentPage) }
        }
    }
}