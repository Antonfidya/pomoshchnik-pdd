package ru.p10.pdd.data

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.core.DiagramCar
import ru.p10.pdd.core.DiagramState
import java.io.File
import java.security.MessageDigest
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CaseRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = CaseRepository(context)

    @Test
    fun caseReopensWithPrivateFieldsAndDeleteLeavesNeighbour() = runBlocking {
        val original = repository.create()
        val neighbour = repository.create()
        try {
            val changed = original.copy(
                location = "Synthetic private coordinates",
                notes = "Synthetic private annotation",
                diagram = DiagramState(cars = listOf(DiagramCar("car", "A", 0.3f, 0.7f))),
            )
            repository.save(changed)
            repository.save(changed)
            val reopened = CaseRepository(context)
            assertEquals(changed, reopened.observeCase(original.id).first())
            assertEquals(1, reopened.observeCases().first().count { it.id == original.id })
            assertEquals(3, reopened.observeEvents(original.id).first().size)
            val dbFile = File(context.noBackupFilesDir, "cases.db")
            assertTrue(dbFile.isFile)
            for (file in listOf(dbFile, File("${dbFile.path}-wal")).filter(File::isFile)) {
                val contents = file.readBytes().decodeToString()
                assertFalse(contents.contains(changed.location))
                assertFalse(contents.contains(changed.notes))
            }
            reopened.delete(original.id)
            assertNull(reopened.observeCase(original.id).first())
            assertTrue(reopened.observeEvents(original.id).first().isEmpty())
            assertEquals(neighbour, reopened.observeCase(neighbour.id).first())
        } finally {
            repository.delete(original.id)
            repository.delete(neighbour.id)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun originalHashAndPreviewSurviveImportWhileInvalidFilesAreRejected() = runBlocking {
        val draft = repository.create()
        val neighbour = repository.create()
        val png = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
            Base64.DEFAULT,
        )
        val digest = MessageDigest.getInstance("SHA-256").digest(png).joinToString("") { "%02x".format(it) }
        val uris = mutableListOf<Uri>()
        try {
            val valid = photo("image/png", ".png", png).also(uris::add)
            val established = repository.importImage(neighbour.id, valid)
            val asset = repository.importImage(draft.id, valid)
            assertEquals(digest, asset.sha256)
            assertEquals(png.size.toLong(), asset.bytes)
            assertEquals("image/png", asset.mime)
            val preview = repository.readPreview(asset.id)
            val bitmap = BitmapFactory.decodeByteArray(preview, 0, preview.size)
            assertNotNull(bitmap)
            assertEquals(1, bitmap.width)
            bitmap.recycle()
            val images = File(context.noBackupFilesDir, "case-images")
            val file = File(images, "${asset.id}.image")
            assertEquals(png.size.toLong() + 28, file.length())
            assertFalse(file.readBytes().copyOf(8).contentEquals(png.copyOf(8)))
            val differentMime = photo("image/jpeg", ".jpg", png).also(uris::add)
            val invalidSignature = photo("image/png", ".png", "not a photo".encodeToByteArray()).also(uris::add)
            val oversized = photo("image/png", ".png", png.copyOf(20 * 1024 * 1024 + 1)).also(uris::add)
            for (rejected in listOf(differentMime, invalidSignature, oversized)) {
                try {
                    repository.importImage(draft.id, rejected)
                    fail("Invalid photo was imported")
                } catch (_: IllegalArgumentException) {
                    // The validation failure must leave the committed evidence untouched.
                }
            }
            assertEquals(listOf(asset), repository.observeEvidence(draft.id).first())
            assertTrue(images.listFiles()!!.none { it.extension == "pending" })
            repository.delete(draft.id)
            assertFalse(file.exists())
            assertEquals(listOf(established), repository.observeEvidence(neighbour.id).first())
        } finally {
            uris.forEach { context.contentResolver.delete(it, null, null) }
            repository.delete(draft.id)
            repository.delete(neighbour.id)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun reopeningAfterInterruptedDeleteRemovesOrphanAndKeepsNeighbourPhoto() = runBlocking {
        val neighbour = repository.create()
        val png = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
            Base64.DEFAULT,
        )
        val uri = photo("image/png", ".png", png)
        val images = File(context.noBackupFilesDir, "case-images")
        val orphan = File(images, "${UUID.randomUUID()}.image")
        try {
            val asset = repository.importImage(neighbour.id, uri)
            val neighbourFile = File(images, "${asset.id}.image")
            neighbourFile.copyTo(orphan)
            assertTrue(orphan.isFile)

            val reopened = CaseRepository(context)
            assertEquals(neighbour, reopened.observeCase(neighbour.id).first())
            assertFalse("Opening storage must finish the interrupted deletion", orphan.exists())
            assertTrue(neighbourFile.isFile)
            assertEquals(listOf(asset), reopened.observeEvidence(neighbour.id).first())
            assertTrue(reopened.readPreview(asset.id).isNotEmpty())
        } finally {
            orphan.delete()
            context.contentResolver.delete(uri, null, null)
            repository.delete(neighbour.id)
        }
    }

    private fun photo(mime: String, extension: String, bytes: ByteArray): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "P10-test-${System.nanoTime()}$extension")
            put(MediaStore.Images.Media.MIME_TYPE, mime)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        requireNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
        return uri
    }
}

