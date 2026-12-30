package ru.p10.pdd.integration

import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity
import ru.p10.pdd.data.CaseRepository

@RunWith(AndroidJUnit4::class)
class AppearanceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun savedAppearanceUpdatesOrdinaryIconsAndStatusBarAcrossThemes() {
        val app = compose.activity.applicationContext
        val prefs = app.getSharedPreferences("appearance", 0)
        val repository = CaseRepository(app)
        val draft = runBlocking { repository.create() }
        try {
            prefs.edit().clear().putInt("mode", 1).commit()
            compose.activityRule.scenario.recreate()
            assertStatusBar(usesDarkIcons = true)
            assertInspector(0xff1c6eae)
            assertIcon("Задать вопрос", 0xff1a5eae)
            openProfile()
            val field = compose.onNodeWithText("Обычные значки • HEX")
            field.performScrollTo().performTextReplacement("#EFDFC6")
            compose.onNodeWithText("Применить предложенные цвета").performScrollTo().performClick()
            field.performScrollTo().performTextReplacement("#315D52")
            tap("Сохранить цвета")

            compose.activityRule.scenario.recreate()
            compose.onNodeWithText("Главная").performClick()
            for (action in listOf("Задать вопрос", "Дорожные знаки", "Штрафы", "Справочник", "Продолжить дело")) {
                assertIcon(action, 0xff315d52)
            }
            assertIcon("Мои ДТП", 0xff9a2837)
            openProfile()
            tap("Тёмная • Уголь")
            assertStatusBar(usesDarkIcons = false)
            compose.onNodeWithText("Главная").performClick()
            assertInspector(0xff91ceff)
            assertIcon("Задать вопрос", 0xff86bfff)
            assertIcon("Мои ДТП", 0xffffa4a8)
        } finally {
            prefs.edit().clear().commit()
            runBlocking { repository.delete(draft.id) }
        }
    }

    private fun openProfile() = compose.onNodeWithText("Профиль").performScrollTo().performClick()

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun assertStatusBar(usesDarkIcons: Boolean) {
        val activity = compose.activity
        compose.runOnIdle {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            assertEquals(usesDarkIcons, controller.isAppearanceLightStatusBars)
        }
    }

    private fun assertInspector(tint: Long) {
        assertIcon("Остановил инспектор", tint)
        assertIcon("Остановил инспектор", tint, right = true)
    }

    private fun assertIcon(action: String, tint: Long, right: Boolean = false) {
        val pixels = compose.onNodeWithTag("action-$action").performScrollTo().captureToImage().toPixelMap()
        val region = if (right) pixels.width * 4 / 5 until pixels.width else 0 until pixels.width / 5
        val exactColorPixels = region.sumOf { x ->
            (0 until pixels.height).count { y -> pixels[x, y].toArgb() == tint.toInt() }
        }
        assertTrue("Expected ${if (right) "right" else "left"} $action icon tint $tint", exactColorPixels > 45)
    }
}
