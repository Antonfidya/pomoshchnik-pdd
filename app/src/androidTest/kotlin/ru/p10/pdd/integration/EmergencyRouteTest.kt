package ru.p10.pdd.integration

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.data.CaseRepository
import ru.p10.pdd.ui.PddApp

@RunWith(AndroidJUnit4::class)
class EmergencyRouteTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun bothEntriesShowStopWarningAndDialBeforeAnyAnswer() {
        val repository = CaseRepository(InstrumentationRegistry.getInstrumentation().targetContext)
        compose.setContent { PddApp(repository, dialEmergency = { error("Unexpected dial") }) { _, _ -> } }
        for (entry in listOf("ДТП — что делать", "ДТП")) {
            compose.onNodeWithText(entry).performClick()
            compose.onNodeWithText("Остановите автомобиль. Пользуйтесь приложением, когда это безопасно.")
                .assertIsDisplayed()
            compose.onNodeWithText("Открыть набор 112").assertIsDisplayed()
            compose.onNodeWithText("Не уверен(а)").performClick()
            compose.onNodeWithText("Открыть набор 112").assertIsDisplayed()
            compose.onNodeWithText("П. 2.6. Если в результате ДТП погибли или ранены люди,", substring = true)
                .assertIsDisplayed()
            compose.onNodeWithText("Главная").performClick()
        }
    }

    @Test
    fun dangerShowsDialWithoutInvokingItAndSurfacesFailureOnExplicitTap() {
        val repository = CaseRepository(InstrumentationRegistry.getInstrumentation().targetContext)
        var dialRequests = 0
        compose.setContent {
            PddApp(repository, dialEmergency = { dialRequests++; false }) { _, _ -> }
        }
        compose.onNodeWithText("ДТП — что делать").assertIsDisplayed().performClick()
        compose.onNodeWithText("Есть опасность").assertIsDisplayed().performClick()
        val dial = compose.onNodeWithText("Открыть набор 112")
        dial.assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, dialRequests) }
        dial.performClick()
        compose.onNodeWithText("Набор недоступен. Позвоните по номеру 112 с другого телефона.")
            .assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, dialRequests) }
    }
}
