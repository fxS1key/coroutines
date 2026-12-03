package lab.proof

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import lab.fixed.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImportTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val client = PageClient()

    private fun newImport(ext: String = "kt") = Import(client, ext, 3)
    private fun finish(imp: Import) = runBlocking { imp.start(scope).join() }

    @Test
    fun coldFlow() {
        val flow = newImport().files()
        assertEquals(emptyList<Int>(), client.requestedPages)
        runBlocking { flow.toList(); flow.toList() }
        assertEquals(listOf(1, 2, 1, 2), client.requestedPages)
    }

    @Test
    fun kotlinLimit3() {
        val imp = newImport()
        finish(imp)
        println("normal run: requests=${client.requestedPages} progress=${imp.progress.value}")
        assertEquals(ImportProgress(Status.DONE, 3, 24), imp.progress.value)
        assertEquals(listOf(1, 2), client.requestedPages)
    }

    @Test
    fun noJavaFiles() {
        val imp = newImport("java")
        finish(imp)
        assertEquals(ImportProgress(Status.DONE, 0, 0), imp.progress.value)
        assertEquals(listOf(1, 2, 3), client.requestedPages)
    }

    @Test
    fun lateObserver() = runBlocking {
        client.pausePage = 2
        val imp = newImport()
        val job = imp.start(scope)
        client.requestStarted.await()
        assertEquals(ImportProgress(Status.RUNNING, 1, 12), imp.progress.first())
        client.release.complete(Unit)
        job.join()
        assertEquals(ImportProgress(Status.DONE, 3, 24), imp.progress.value)
        assertEquals(listOf(1, 2), client.requestedPages)
    }

    @Test
    fun pageFails() {
        client.failPage = 2
        val imp = newImport()
        finish(imp)
        assertEquals(ImportProgress(Status.ERROR, 1, 12, 2), imp.progress.value)
        assertEquals(listOf(1, 2), client.requestedPages)
    }

    @Test
    fun cancelled() = runBlocking {
        client.pausePage = 2
        val imp = newImport()
        val job = imp.start(scope)
        client.requestStarted.await()
        job.cancelAndJoin()
        println("interrupted run: requests=${client.requestedPages} progress=${imp.progress.value}")
        assertEquals(ImportProgress(Status.CANCELLED, 1, 12), imp.progress.value)
        assertEquals(listOf(1, 2), client.requestedPages)
        assertTrue(job.isCancelled)
    }

    @Test
    fun resumeAfterError() {
        client.failPage = 2
        val imp = newImport()
        finish(imp)
        client.failPage = null
        runBlocking { imp.resume(scope).join() }
        assertEquals(ImportProgress(Status.DONE, 3, 24), imp.progress.value)
        assertEquals(listOf(1, 2, 2), client.requestedPages)
    }

    @Test
    fun restartAfterError() {
        client.failPage = 2
        finish(newImport())
        client.failPage = null
        val fresh = newImport()
        finish(fresh)
        assertEquals(ImportProgress(Status.DONE, 3, 24), fresh.progress.value)
        assertEquals(listOf(1, 2, 1, 2), client.requestedPages)
    }

    @Test
    fun fewerFilesThanLimit() {
        // kt-файлы: a.kt (10) + b.kt (4) = 14 строк, всего 2 файла
        val own = PageClient(mapOf(
            1 to Page(listOf(FileEntry("a.kt", 10), FileEntry("x.txt", 99)), 2),
            2 to Page(listOf(FileEntry("b.kt", 4)), 3),
            3 to Page(listOf(FileEntry("y.md", 1)), null),
        ))
        val imp = Import(own, "kt", 3)
        runBlocking { imp.start(scope).join() }
        assertEquals(ImportProgress(Status.DONE, 2, 14), imp.progress.value)
        assertEquals(listOf(1, 2, 3), own.requestedPages)
    }
}