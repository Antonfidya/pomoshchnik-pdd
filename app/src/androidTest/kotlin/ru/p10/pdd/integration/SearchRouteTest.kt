package ru.p10.pdd.integration

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.speech.RecognizerIntent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity

@RunWith(AndroidJUnit4::class)
class SearchRouteTest {
    @get:Rule(order = 0) val clean = CleanSearchSettings()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun consultantSearchUsesSubmittedTextAndSurvivesRecreation() {
        tap("Задать вопрос")
        val query = compose.onNodeWithText("Ваш вопрос")
        query.performTextReplacement("2.5")
        compose.onNodeWithText("Результаты", substring = true).assertDoesNotExist()
        tap("Найти ответ")
        compose.onNodeWithText("П. 2.5 •", substring = true).assertExists()
        query.performScrollTo().performTextReplacement("2.6.1")
        compose.onNodeWithText("П. 2.5 •", substring = true).assertExists()

        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("2.6.1").assertExists()
        compose.onNodeWithText("П. 2.5 •", substring = true).assertExists()
        tap("Найти ответ")
        compose.onNodeWithText("П. 2.6.1 •", substring = true).assertExists()
    }

    @Test
    fun inspectorUsesCalendarForDateAndAllowsReset() {
        tap("Остановил инспектор")
        tap("Назвали пункт или статью")
        tap("Выбрать дату")
        compose.onNodeWithText(", 15 ", substring = true).performClick()
        compose.onNodeWithTag("guide.date.confirm").performClick()
        compose.onNodeWithText("Сбросить дату").assertExists()
        compose.activityRule.scenario.recreate()
        tap("Сбросить дату")
        compose.onNodeWithText("Выбрать дату").assertExists()
    }

    @Test
    fun dictationFillsTextAndVoiceSearchSubmitsIt() {
        tap("Остановил инспектор")
        tap("Описать ситуацию")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val recognized = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("2.5"))
        val monitor = instrumentation.addMonitor(
            IntentFilter(RecognizerIntent.ACTION_RECOGNIZE_SPEECH),
            Instrumentation.ActivityResult(Activity.RESULT_OK, recognized),
            true,
        )
        try {
            tap("Продиктовать")
            compose.onNodeWithText("2.5").assertExists()
            compose.onNodeWithText("Результаты", substring = true).assertDoesNotExist()
            tap("Продиктовать и найти")
            compose.onNodeWithText("П. 2.5 •", substring = true).assertExists()
            assertEquals(2, monitor.hits)
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun signBookOpensASignWithItsMeaningPointsFinesAndPrintedPage() {
        tap("Дорожные знаки")
        await("1. Предупреждающие знаки")
        compose.onNodeWithText("Запрещающие").performScrollTo().performClick()
        await("3. Запрещающие знаки")
        compose.onNodeWithText("Номер или название знака").performTextReplacement("3.27")
        await("Остановка запрещена")
        compose.onNodeWithText("Остановка запрещена").performClick()
        compose.onNodeWithText("3.27. Остановка запрещена").assertIsDisplayed()
        compose.onNodeWithText("Запрещаются остановка и стоянка транспортных средств.").assertExists()
        compose.onNodeWithText("КоАП РФ · ст. 12.16 ч. 4").assertExists()
        compose.onNodeWithText("Штраф 2\u00a0250 ₽").assertExists()
        tap("Страница приложения 1 · офлайн")
        awaitSourcePage(72)
        compose.activityRule.scenario.recreate()
        awaitSourcePage(72)
        tap("Следующий")
        compose.onNodeWithText("3.28. Стоянка запрещена").assertIsDisplayed()
        tap("Ко всем знакам")
        compose.onNodeWithText("Номер или название знака").assertIsDisplayed()
    }

    @Test
    fun finesFilterWhileTypingAndShowTheSumWithDiscount() {
        tap("Штрафы")
        await("Как платить")
        val field = compose.onNodeWithText("Нарушение, статья или скорость")
        field.performTextReplacement("12.9.2")
        compose.onNodeWithText("КоАП РФ · ст. 12.9 ч. 2").assertIsDisplayed()
        compose.onNodeWithText("Штраф 750 ₽").assertIsDisplayed()
        compose.onNodeWithText("Со скидкой 562,50 ₽").assertIsDisplayed()
        compose.onNodeWithText("КоАП РФ · ст. 12.9 ч. 3").assertDoesNotExist()
        compose.onNodeWithText("Штраф 750 ₽").performClick()
        compose.onNodeWithText("более 20, но не более 40", substring = true).assertExists()
        compose.onNodeWithText("12.9.2").performTextReplacement("превысил на 15")
        compose.onNodeWithText("не более чем на 20 км/ч", substring = true).assertIsDisplayed()
    }

    @Test
    fun libraryTabsOpenTheRulesAndTheInsuranceLawOffline() {
        tap("Задать вопрос")
        compose.onNodeWithText("Справочник").performClick()
        await("Содержание")
        tap("11. Обгон, опережение, встречный разъезд")
        compose.onNodeWithText("11.4. Обгон запрещен", substring = true).assertExists()
        compose.onNodeWithText("ОСАГО").performClick()
        await("Содержание")
        compose.onNodeWithText("До 400\u00a0000 ₽", substring = true).assertExists()
        compose.onNodeWithText("Статья или слово").performScrollTo().performTextReplacement("прямое возмещение")
        tap("Найти")
        await("Закон об ОСАГО, ст. 14.1")
        compose.onNodeWithText("Сверить законы").performClick()
        compose.onNodeWithText("Сверить сейчас").assertIsDisplayed()
        compose.onNodeWithText("На телефоне: ред. от 28.08.2026").assertExists()
    }

    @Test
    fun inspectorCanOpenTheKoapFineCardDirectly() {
        tap("Остановил инспектор")
        tap("Назвали пункт или статью")
        tap("КоАП РФ")
        compose.onNodeWithText("Пункт или статья").performTextReplacement("ч. 2 ст. 12.12")
        tap("Найти")
        await("КоАП РФ · ст. 12.12 ч. 2")
        compose.onNodeWithText("Штраф 800 ₽").assertExists()
        compose.onNodeWithText("КоАП РФ · ст. 12.12 ч. 1").assertDoesNotExist()
    }

    private fun await(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun awaitSourcePage(page: Int) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription("Страница $page приложения 1").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }
}
