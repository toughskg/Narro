package com.blueskk.narro.app.data.repository

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.blueskk.narro.app.data.local.db.NarroDatabase
import com.blueskk.narro.app.domain.model.ImportFailure
import com.blueskk.narro.app.domain.model.ImportStage
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentImportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var directory: File
    private lateinit var database: NarroDatabase
    private lateinit var repository: DocumentRepositoryImpl

    @Before
    fun setup() {
        directory = File(context.cacheDir, "import-test-${UUID.randomUUID()}").apply { mkdirs() }
        database = Room.inMemoryDatabaseBuilder(context, NarroDatabase::class.java).build()
        repository = DocumentRepositoryImpl(context.contentResolver, database, directory)
    }

    @After
    fun cleanup() {
        database.close()
        directory.deleteRecursively()
    }

    @Test
    fun mhtIsRegisteredAsReadableUtf8AndDeduplicatedAgainstText() = runBlocking {
        val source = File(directory, "saved.MHT").apply {
            writeText("MIME-Version: 1.0\r\nContent-Type: multipart/related; boundary=a\r\n\r\n" +
                "--a\r\nContent-Type: text/html; charset=utf-8\r\n\r\n" +
                "<html><body><script>ignore()</script><article><p>추출한 본문입니다.</p></article></body></html>\r\n--a--\r\n")
        }
        val document = repository.importDocument(Uri.fromFile(source), false) { }
        assertEquals("saved.txt", document.displayName)
        assertEquals("추출한 본문입니다.", repository.loadSegmentWindow(document.id, 0).single().text)
        val plain = File(directory, "same.txt").apply { writeText("추출한 본문입니다.") }
        try {
            repository.importDocument(Uri.fromFile(plain), false) { }
            fail("Expected duplicate extracted content")
        } catch (failure: ImportFailure.Duplicate) {
            assertEquals("saved.txt", failure.existingName)
        }
        assertEquals(1, repository.observeDocuments().first().size)
        assertTrue(File(directory, "tmp").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun unreadableAndCancelledMhtLeaveNoRowsOrFiles() = runBlocking {
        val source = File(directory, "invalid.mht").apply {
            writeText("Content-Type: text/html; charset=unknown-encoding\r\n\r\n<p>Text</p>")
        }
        try {
            repository.importDocument(Uri.fromFile(source), false) { }
            fail("Expected invalid archive")
        } catch (failure: ImportFailure) {
            assertSame(ImportFailure.InvalidArchive, failure)
        }
        source.writeText("Content-Type: text/html; charset=utf-8\r\n\r\n<p>본문</p>")
        val import = launch {
            val job = currentCoroutineContext()[Job]!!
            repository.importDocument(Uri.fromFile(source), false) {
                if (it.stage == ImportStage.CONVERTING) job.cancel()
            }
        }
        import.join()
        assertTrue(import.isCancelled)
        assertTrue(repository.observeDocuments().first().isEmpty())
        assertTrue(File(directory, "tmp").listFiles().orEmpty().isEmpty())
        assertTrue(File(directory, "documents").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun validDocumentWithWhitespaceSampleIsImportedAndIndexed() = runBlocking {
        val source = File(directory, "input.txt").apply { writeText(" ".repeat(65536) + "본문입니다.") }
        val document = repository.importDocument(Uri.fromFile(source), false) { }
        assertEquals(1, document.totalSentenceCount)
        assertEquals(1, repository.observeDocuments().first().size)
        assertTrue(repository.loadSegmentWindow(document.id, 0).single().text.endsWith("본문입니다."))
        assertTrue(File(directory, "tmp").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun metadataPermissionFailureBecomesImportFailure() = runBlocking {
        try {
            repository.importDocument(Uri.parse("content://com.blueskk.narro.test.denied/document"), false) { }
            fail("Expected CannotOpen")
        } catch (failure: ImportFailure) {
            assertSame(ImportFailure.CannotOpen, failure)
        }
        assertTrue(repository.observeDocuments().first().isEmpty())
    }

    @Test
    fun cancelledConversionAndParsingLeaveNoFilesOrRows() = runBlocking {
        val source = File(directory, "input.txt").apply { writeText("문장입니다.\n".repeat(100000)) }
        for (stage in listOf(ImportStage.CONVERTING, ImportStage.PARSING, ImportStage.SAVING)) {
            val import = launch {
                val job = currentCoroutineContext()[Job]!!
                repository.importDocument(Uri.fromFile(source), false) {
                    if (it.stage == stage && (stage != ImportStage.CONVERTING || it.processedBytes > 0)) job.cancel()
                }
            }
            import.join()
            assertTrue(import.isCancelled)
            assertTrue(repository.observeDocuments().first().isEmpty())
            assertTrue(File(directory, "tmp").listFiles().orEmpty().isEmpty())
            assertTrue(File(directory, "documents").listFiles().orEmpty().isEmpty())
        }
    }
}
