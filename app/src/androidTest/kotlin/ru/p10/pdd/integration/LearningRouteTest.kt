package ru.p10.pdd.integration

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity
import ru.p10.pdd.core.LearningProgress
import ru.p10.pdd.core.LicenceCategory
import ru.p10.pdd.core.Question
import ru.p10.pdd.core.QuestionBook
import ru.p10.pdd.core.QuestionKit
import ru.p10.pdd.ui.LearningLibrary
import ru.p10.pdd.ui.LearningStore

/** Works on a synthetic set, so the official questions may change freely. */
private class SyntheticQuestions : ExternalResource() {
    private val kit = QuestionKit("test", "Учебный", (1..3).flatMap { ticket ->
        (1..20).map { Question("$ticket-$it", ticket, it, "Синтетический вопрос $ticket.$it", listOf("Верный вариант", "Неверный вариант"), 0,
            comment = "Пояснение $ticket.$it", points = listOf("11.4")) }
    })

    override fun before() {
        LearningLibrary.substitute = QuestionBook("Учебная редакция", "2026-12-30", "Синтетика", "https://example.test/",
            listOf(LicenceCategory("B", "Легковые", "test"), LicenceCategory("BE", "С прицепом", note = "Теорию не сдают")), listOf(kit))
        clean()
    }

    override fun after() {
        LearningLibrary.substitute = null
        clean()
    }

    private fun clean() = runBlocking {
        LearningStore.get(InstrumentationRegistry.getInstrumentation().targetContext).update { LearningProgress() }
    }
}

@RunWith(AndroidJUnit4::class)
class LearningRouteTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(SyntheticQuestions()).around(compose)

    @Test
    fun ticketWithMistakeIsExplainedRepeatedAndClosed() {
        openLearning()
        openTicket(1)
        answer(1, wrong = true)
        awaitText("Пояснение 1.1")
        tap("Следующий вопрос")
        answer(2, wrong = false)
        tap("Следующий вопрос")

        compose.activityRule.scenario.recreate()
        awaitText("Синтетический вопрос 1.3")
        (3..20).forEach {
            answer(it, wrong = false)
            tap(if (it < 20) "Следующий вопрос" else "Показать итог")
        }
        awaitText("Билет 1: 1 ошибка")
        compose.onNodeWithText("Пояснение 1.1").performScrollTo().assertIsDisplayed()
        tap("Личный билет из этих ошибок")
        awaitText("Личный билет 1")
        tap("Начать")
        awaitText("Синтетический вопрос 1.1")
        compose.onNodeWithTag("option-0").performClick()
        tap("Показать итог")
        awaitText("Личный билет 1 закрыт")
        tap("Назад")

        tap("Билеты")
        compose.onNodeWithTag("tickets").performScrollToNode(hasContentDescription("Билет 1, 1 ошибка"))
        compose.onNodeWithContentDescription("Билет 1, 1 ошибка").performClick()
        tap("Пересдать")
        (1..20).forEach {
            answer(it, wrong = false)
            tap(if (it < 20) "Следующий вопрос" else "Показать итог")
        }
        awaitText("Билет 1 закрыт")
        tap("Назад")
        tap("Ошибки")
        compose.onNodeWithText("Изучены: 1").assertExists()
    }

    @Test
    fun examHidesAnswersAndAddsQuestionsAfterMistake() {
        openLearning()
        tap("Начать экзамен")
        repeat(20) { place ->
            compose.onNodeWithTag(if (place == 0) "option-1" else "option-0").performScrollTo().performClick()
            compose.onNodeWithText("Правильный ответ", substring = true).assertDoesNotExist()
            tap("Ответить")
        }
        awaitText("Вопрос 21 из 25 • дополнительный")
        repeat(5) {
            compose.onNodeWithTag("option-0").performScrollTo().performClick()
            tap("Ответить")
        }
        awaitText("Экзамен сдан")
    }

    @Test
    fun categoryWithoutTheoryExplainsItself() {
        openLearning()
        tap("BE")
        awaitText("Теорию не сдают")
        compose.onNodeWithText("Начать экзамен").assertDoesNotExist()
    }

    @Test
    fun topicIsFoundReadAndRemembered() {
        openLearning()
        tap("Учебник")
        awaitText("Найти в учебнике")
        compose.onNodeWithTag("topics").performScrollToNode(hasText("Обгон", substring = true))
        compose.onAllNodesWithText("Обгон", substring = true)[0].performClick()
        compose.onNodeWithTag("topic").performScrollToNode(hasText("Отметить прочитанной"))
        tap("Отметить прочитанной")
        awaitText("Снять отметку «прочитано»")
    }

    private fun openLearning() {
        compose.onNodeWithText("Обучение").performClick()
        awaitText("Билеты")
    }

    private fun openTicket(number: Int) {
        compose.onNodeWithTag("tickets").performScrollToNode(hasContentDescription("Билет $number, не начат"))
        compose.onNodeWithTag("ticket-$number").performClick()
    }

    private fun answer(number: Int, wrong: Boolean) {
        awaitText("Синтетический вопрос 1.$number")
        compose.onNodeWithTag(if (wrong) "option-1" else "option-0").performScrollTo().performClick()
    }

    private fun tap(text: String) {
        awaitText(text)
        val node = compose.onAllNodesWithText(text)[0]
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun awaitText(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
}
