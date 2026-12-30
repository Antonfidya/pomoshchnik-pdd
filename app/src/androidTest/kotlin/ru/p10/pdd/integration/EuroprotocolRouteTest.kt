package ru.p10.pdd.integration

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity
import ru.p10.pdd.core.CarPhase
import ru.p10.pdd.data.CaseRepository

@RunWith(AndroidJUnit4::class)
class EuroprotocolRouteTest {
    @get:Rule(order = 0) val clean = CleanSearchSettings()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    private val prefs get() = compose.activity.getSharedPreferences("accident_plan", Context.MODE_PRIVATE)
    private val repository by lazy { CaseRepository(compose.activity) }

    @Before
    fun freshPlan() {
        prefs.edit().clear().commit()
        compose.activityRule.scenario.recreate()
    }

    @After
    fun removePlan() {
        prefs.getString("case", null)?.let { runBlocking { repository.delete(it) } }
        prefs.edit().clear().commit()
    }

    @Test
    fun agreedCrashLeadsThroughDiagramNoticeAndQuestion() {
        answer("Две машины", "Да, на месте", "Нет, только машины", "Да, у обоих", "Согласен, спора нет")
        compose.onNodeWithText("Европротокол без полиции").assertIsDisplayed()

        tap("5. Нарисуйте схему")
        tap("Примеры ДТП со схемами")
        tap("Перестроение")
        tap("Взять эту схему")
        awaitText("Схема")
        val id = checkNotNull(prefs.getString("case", null))
        compose.waitUntil(10_000) { stored(id).diagram.cars.size == 4 }
        val before = stored(id).diagram.cars.first { it.label == "A" && it.phase == CarPhase.IMPACT }
        compose.onNodeWithContentDescription("Схема ДТП, Несколько полос").performScrollTo()
            .performTouchInput {
                val inset = 24 * compose.activity.resources.displayMetrics.density
                val from = Offset(inset + before.x * (width - 2 * inset), inset + before.y * (height - 2 * inset))
                down(from)
                moveTo(from + Offset(width * .1f, height * .1f))
                moveTo(from + Offset(width * .2f, height * .2f))
                up()
            }
        compose.waitUntil(10_000) { stored(id).diagram.cars.first { it.id == before.id }.x > before.x + .1f }

        tap("К плану действий")
        tap("7. Заполните извещение о ДТП")
        tap("Черновик извещения")
        awaitText("П. 1")
        compose.onNode(hasText("П. 1") and hasSetTextAction()).performScrollTo().performTextReplacement("Учебное место")
        compose.waitUntil(10_000) { stored(id).notice["1"] == "Учебное место" }

        tap("Спросить ИИ о моём ДТП")
        awaitText("Проверьте и дополните текст. Уберите имена, телефоны и номера машин.")
        assertNotNull(compose.onNode(hasText("Разбери ДТП предварительно", substring = true) and hasSetTextAction()).fetchSemanticsNode())
        tap("Назад")
        compose.onNodeWithText("Европротокол без полиции").assertIsDisplayed()
    }

    @Test
    fun refusalLeadsToPoliceAndChangedAnswersKeepTheTime() {
        answer("Две машины", "Да, на месте", "Нет, только машины", "Да, у обоих", "Отказывается подписывать")
        compose.onNodeWithText("Второй водитель отказывается").assertIsDisplayed()
        compose.onNodeWithContentDescription("Сделано: Обезопасьте место").performScrollTo().performClick()
        compose.onNodeWithText("Сделано 1 из", substring = true).assertExists()
        val started = prefs.getLong("started", 0)
        assertTrue(started > 0)

        tap("Изменить ответы")
        questions("Одна машина и препятствие")
        compose.onNodeWithText("Столкновение с препятствием").assertIsDisplayed()
        assertEquals(started, prefs.getLong("started", 0))
        compose.activityRule.scenario.recreate()
        awaitText("Столкновение с препятствием")
    }

    @Test
    fun injuredPeopleGetTheirOwnPlan() {
        compose.onNodeWithText("ДТП — что делать").performClick()
        tap("Опасности нет")
        tap("Да")
        tap("Что делать дальше • по шагам")
        compose.onNodeWithText("Есть пострадавшие").assertIsDisplayed()
        compose.onNodeWithText("Открыть набор 112").assertIsDisplayed()
    }

    private fun answer(vararg answers: String) {
        compose.onNodeWithText("ДТП — что делать").performClick()
        questions(*answers)
    }

    private fun questions(vararg answers: String) {
        tap("Опасности нет")
        tap("Нет, только имущество")
        tap("Нет")
        answers.forEach(::tap)
    }

    private fun stored(id: String) = runBlocking { checkNotNull(repository.observeCase(id).first()) }

    private fun tap(text: String) {
        awaitText(text)
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
