package ru.p10.pdd.integration

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity
import ru.p10.pdd.core.AccidentDraft
import ru.p10.pdd.data.CaseRepository
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CaseDeadEndsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val repository by lazy { CaseRepository(compose.activity) }
    private val cases = mutableListOf<String>()
    private val photos = mutableListOf<Uri>()

    @After
    fun cleanUp() = runBlocking {
        photos.forEach { compose.activity.contentResolver.delete(it, null, null) }
        cases.forEach { repository.delete(it) }
    }

    @Test
    fun safetySectionOpensAccidentHelpAndKeepsTheEdit() {
        val draft = newCase()
        openSection(draft, "Обстоятельства")
        field("Обстоятельства", "Учебная запись перед помощью")
        tap("К карточке дела")
        tap("Безопасность")
        tap("Открыть помощь при ДТП")
        compose.onNodeWithText("Открыть набор 112").assertIsDisplayed()
        compose.waitUntil(10_000) { stored(draft).notes == "Учебная запись перед помощью" }
    }

    @Test
    fun tapOnDiagramWithoutSelectedCarExplainsWhatToDo() {
        val draft = newCase()
        openSection(draft, "Схема")
        tapDiagram()
        compose.onNodeWithText("Сначала нажмите «Добавить машину».").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tap("Добавить машину")
        compose.onNodeWithText("Сначала нажмите «Добавить машину».").assertDoesNotExist()
        // The selection is not stored, so a reopened diagram has a car but no chosen one.
        tap("К карточке дела")
        tap("Схема")
        tapDiagram()
        compose.onNodeWithText("Сначала выберите машину под схемой.").assertIsDisplayed()
        tap("A • Неизвестно")
        compose.onNodeWithText("Сначала выберите машину под схемой.").assertDoesNotExist()
    }

    @Test
    fun validDateIsSavedAtOnceAndInvalidOneNeverReplacesIt() {
        val draft = newCase()
        openSection(draft, "Обстоятельства")
        field(DATE, "05.03.2026 14:30")
        compose.waitUntil(10_000) { stored(draft).eventAtMillis != null }
        val saved = stored(draft).eventAtMillis

        field(DATE, "31.02.2026 14:30")
        compose.onNodeWithText("Это значение не сохранено. Осталась прежняя дата: 05.03.2026 14:30.", substring = true)
            .performScrollTo().assertIsDisplayed()
        tap("К карточке дела")
        assertEquals(saved, stored(draft).eventAtMillis)
        tap("Обстоятельства")
        compose.onNodeWithText("05.03.2026 14:30").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("05.03.2026 14:30").performTextClearance()
        compose.waitUntil(10_000) { stored(draft).eventAtMillis == null }
        assertNull(stored(draft).eventAtMillis)
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun photoIsDeletedWithItsFileOnlyAfterConfirmation() {
        val draft = newCase()
        val asset = runBlocking { repository.importImage(draft.id, photo()) }
        val images = File(compose.activity.noBackupFilesDir, "case-images")
        val file = File(images, "${asset.id}.image")
        assertTrue(file.isFile)
        openSection(draft, "Доказательства")

        awaitText("Удалить фото")
        tap("Удалить фото")
        compose.onNodeWithText("Отмена").performClick()
        assertTrue(file.isFile)

        val database = compose.activity.noBackupFilesDir.resolve("cases.db")
        SQLiteDatabase.openDatabase(database.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL(
                """CREATE TRIGGER acceptance_reject_photo_delete BEFORE DELETE ON evidence
                    BEGIN SELECT RAISE(ABORT, 'synthetic delete failure'); END""",
            )
            try {
                tap("Удалить фото")
                compose.onNodeWithText("Удалить").performClick()
                awaitText("Не удалось удалить фото. Проверьте список и свободное место, затем повторите.")
                assertTrue(file.isFile)
                assertEquals(listOf(asset), runBlocking { repository.observeEvidence(draft.id).first() })
            } finally {
                db.execSQL("DROP TRIGGER acceptance_reject_photo_delete")
            }
        }

        tap("Удалить фото")
        compose.onNodeWithText("Удалить").performClick()
        awaitText("В деле нет фотографий.")
        compose.waitUntil(10_000) { !file.exists() }
        assertFalse(images.listFiles().orEmpty().any { it.name.startsWith(asset.id) })
        runBlocking {
            assertTrue(repository.observeEvidence(draft.id).first().isEmpty())
            assertEquals("Фото удалено", repository.observeEvents(draft.id).first().first().action)
        }
    }

    private fun newCase(): AccidentDraft = runBlocking {
        val draft = repository.create().copy(location = "Учебное дело " + UUID.randomUUID())
        repository.save(draft)
        cases += draft.id
        draft
    }

    private fun stored(draft: AccidentDraft) = runBlocking { checkNotNull(repository.observeCase(draft.id).first()) }

    private fun openSection(draft: AccidentDraft, section: String) {
        compose.onNodeWithText("Мои ДТП").performScrollTo().performClick()
        awaitText(draft.location)
        tap(draft.location)
        awaitText(section)
        tap(section)
    }

    private fun field(label: String, value: String) {
        compose.onNode(androidx.compose.ui.test.hasText(label) and androidx.compose.ui.test.hasSetTextAction())
            .performScrollTo().performTextReplacement(value)
    }

    private fun tapDiagram() {
        compose.onNodeWithContentDescription("Схема ДТП, Пустая схема").performScrollTo()
            .performTouchInput { click(percentOffset(.15f, .8f)) }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun photo(): Uri {
        val png = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
            Base64.DEFAULT,
        )
        val resolver = compose.activity.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "P10-test-${System.nanoTime()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        photos += uri
        requireNotNull(resolver.openOutputStream(uri)).use { it.write(png) }
        return uri
    }

    private companion object {
        const val DATE = "Дата и время • ДД.ММ.ГГГГ ЧЧ:ММ"
    }
}
