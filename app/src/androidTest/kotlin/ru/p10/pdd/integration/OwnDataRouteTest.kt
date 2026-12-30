package ru.p10.pdd.integration

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity
import ru.p10.pdd.core.LearningProgress
import ru.p10.pdd.data.CaseRepository
import ru.p10.pdd.data.DriverProfile
import ru.p10.pdd.data.PersonalStore
import ru.p10.pdd.ui.LearningStore

private class NewUser : ExternalResource() {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    override fun before() = clean()
    override fun after() = clean()

    private fun clean() = runBlocking {
        context.getSharedPreferences("setup", Context.MODE_PRIVATE).edit().clear().commit()
        CaseRepository(context).run { observeCases().first().forEach { delete(it.id) } }
        PersonalStore.get(context).run { save(DriverProfile()); change { emptyList() } }
        LearningStore.get(context).update { LearningProgress() }
    }
}

@RunWith(AndroidJUnit4::class)
class OwnDataRouteTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(CleanSearchSettings()).around(NewUser()).around(compose)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun newUserFillsOwnDataAndItReachesTheNotice() {
        compose.onNodeWithText("ДТП — что делать").assertIsDisplayed()
        tap("Настроить")
        compose.onNodeWithContentDescription("Заполнить: Мои данные и машина").performScrollTo().performClick()
        type("Фамилия, имя, отчество", "Иванов Иван")
        type("Госномер", "А000АА 00")
        compose.waitUntil(5_000) { runBlocking { PersonalStore.get(context) }.profile == DriverProfile(name = "Иванов Иван", plate = "А000АА 00") }
        tap("Назад")
        compose.onNodeWithText("✓ Заполнено").assertExists()
        tap("Назад")

        val repository = CaseRepository(context)
        val draft = runBlocking { repository.create() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Продолжить дело").fetchSemanticsNodes().isNotEmpty() }
        tap("Продолжить дело")
        tap("Извещение о ДТП")
        tap("Мои данные в B")
        compose.waitUntil(5_000) { runBlocking { repository.observeCase(draft.id).first() }?.notice?.get("14") == "B" }
        val notice = runBlocking { repository.observeCase(draft.id).first() }!!.notice
        assertEquals(mapOf("4.B" to "госномер А000АА 00", "5.B" to "Иванов Иван", "6.B" to "Иванов Иван", "14" to "B"), notice)
        compose.onNodeWithText("Мои данные в A").assertDoesNotExist()
    }

    @Test
    fun trainingTicketsWorkAtOnceAndOwnSetsAreExplained() {
        compose.onNodeWithText("Обучение").performClick()
        awaitText("Учебные вопросы")
        compose.onNodeWithTag("ticket-1").performClick()
        awaitText("Идёт густой снегопад", substring = true)
        tap("Выйти")
        tap("Добавить свои вопросы")
        tap("Как подготовить файл")
        compose.onNodeWithText("Скопировать образец").performScrollTo().assertIsDisplayed()
        tap("Назад")
        awaitText("Учебные вопросы")
    }

    @Test
    fun documentIsTypedInAndNamedBeforeTheQuestionIsSent() {
        tap("Профиль")
        tap("Мои документы")
        tap("Вставить текст")
        type("Название", "Правила страховой")
        type("Текст документа", "Франшиза десять тысяч")
        tap("Сохранить документ")
        awaitText("Документ добавлен.")
        val documents = runBlocking { PersonalStore.get(context) }.documents
        assertEquals(listOf("Правила страховой" to "Франшиза десять тысяч"), documents.map { it.title to it.text })
    }

    @Test
    fun transferNeedsTheSameLongPasswordTwice() {
        tap("Профиль")
        tap("Перенос данных")
        type("Пароль", "короткий1")
        type("Пароль ещё раз", "короткий2")
        awaitText("Пароли не совпадают.")
        compose.onNodeWithText("Создать файл переноса").assertIsNotEnabled()
    }

    private fun type(label: String, text: String) {
        compose.onNode(hasText(label) and hasSetTextAction()).performScrollTo().performTextInput(text)
    }

    private fun tap(text: String) {
        awaitText(text)
        val node = compose.onAllNodesWithText(text)[0]
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun awaitText(text: String, substring: Boolean = false) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
}
