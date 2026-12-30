package ru.p10.pdd.integration

import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity

@RunWith(AndroidJUnit4::class)
class AccidentRouteTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun safeRouteReopensSavedDiagram() {
        compose.onNodeWithText("ДТП — что делать").assertIsDisplayed().performClick()
        tap("Опасности нет")
        tap("Нет, только имущество")
        tap("Нет")
        compose.onNodeWithText("Вы указали, что помехи нет.").assertIsDisplayed()
        tap("Мои ДТП")
        tap("Создать дело")
        awaitText("Схема")
        tap("Схема")
        tap("Шаблон: Пустая схема")
        compose.onNodeWithText("Прямая дорога").performClick()
        tap("Добавить машину")
        tap("Повернуть на 90°")
        awaitText("Сохранено на устройстве")
        tap("К карточке дела")

        compose.activityRule.scenario.recreate()
        // Navigate through the public entry point, including a recreated Activity.
        compose.onNodeWithText("Главная").performClick()
        awaitText("Продолжить дело")
        tap("Продолжить дело")
        awaitText("Схема")
        tap("Схема")
        compose.onNodeWithText("Шаблон: Прямая дорога").performScrollTo().assertIsDisplayed()
        tap("A • Неизвестно")
        compose.onNodeWithText("Машина A • направление 90°").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun lastEditSurvivesImmediateTabSwitchAndActivityRecreation() {
        tap("Мои ДТП")
        tap("Создать дело")
        awaitText("Обстоятельства")
        tap("Обстоятельства")
        val home = checkNotNull(compose.onNodeWithText("Главная").fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action)
        enterPlaceImmediatelyBefore("Учебное место при смене вкладки") { home() }

        awaitText("Продолжить дело")
        tap("Продолжить дело")
        awaitText("Обстоятельства")
        tap("Обстоятельства")
        compose.onNodeWithText("Учебное место при смене вкладки").assertIsDisplayed()

        val activity = compose.activity
        enterPlaceImmediatelyBefore("Учебное место при пересоздании") { activity.recreate() }
        awaitText("Учебное место при пересоздании")
        compose.onNodeWithText("Учебное место при пересоздании").assertIsDisplayed()
        awaitText("Сохранено на устройстве")
    }

    @Test
    fun twoFieldsEditedInOneFrameSurviveImmediateNavigation() {
        tap("Мои ДТП")
        tap("Создать дело")
        awaitText("Обстоятельства")
        tap("Обстоятельства")
        val setPlace = checkNotNull(compose.onNodeWithText("Место").fetchSemanticsNode()
            .config[SemanticsActions.SetText].action)
        val setNotes = checkNotNull(compose.onNode(hasText("Обстоятельства") and hasSetTextAction()).fetchSemanticsNode()
            .config[SemanticsActions.SetText].action)
        val home = checkNotNull(compose.onNodeWithText("Главная").fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action)

        compose.runOnIdle {
            check(setPlace(AnnotatedString("Учебный перекрёсток")))
            check(setNotes(AnnotatedString("Учебное описание происшествия")))
            check(home())
        }

        awaitText("Продолжить дело")
        tap("Продолжить дело")
        awaitText("Обстоятельства")
        tap("Обстоятельства")
        awaitText("Сохранено на устройстве")
        compose.onNodeWithText("Учебное описание происшествия").assertIsDisplayed()
        compose.onNodeWithText("Учебный перекрёсток").assertIsDisplayed()
    }

    @Test
    fun keepsEditingOriginalFactWhenAnotherRowIsAddedOrRemovedInTheSameFrame() {
        tap("Мои ДТП")
        tap("Создать дело")
        awaitText("Обстоятельства")
        tap("Обстоятельства")
        tap("Добавить наблюдение")
        val setFirstSource = actionOnSource(0)
        val add = checkNotNull(compose.onNodeWithText("Добавить наблюдение").fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action)
        val home = checkNotNull(compose.onNodeWithText("Главная").fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            check(add())
            check(setFirstSource(AnnotatedString("Источник первой записи")))
            check(home())
        }

        awaitText("Продолжить дело")
        tap("Продолжить дело")
        awaitText("Обстоятельства")
        tap("Обстоятельства")
        compose.onNodeWithText("Источник первой записи").performScrollTo().assertIsDisplayed()

        val setSecondSource = actionOnSource(1)
        val remove = checkNotNull(compose.onNodeWithText("Убрать наблюдение 1").fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            check(remove())
            check(setSecondSource(AnnotatedString("Источник оставшейся записи")))
        }
        compose.onNodeWithText("Источник оставшейся записи").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Источник первой записи").assertDoesNotExist()
        awaitText("Сохранено на устройстве")
    }

    private fun actionOnSource(index: Int) = checkNotNull(
        compose.onAllNodes(hasText("Источник наблюдения") and hasSetTextAction())[index]
            .fetchSemanticsNode().config[SemanticsActions.SetText].action,
    )

    @Test
    fun failedWriteKeepsTheLatestInputForRetryAfterReturning() {
        tap("Мои ДТП")
        tap("Создать дело")
        awaitText("Обстоятельства")
        tap("Обстоятельства")
        val database = compose.activity.noBackupFilesDir.resolve("cases.db")
        SQLiteDatabase.openDatabase(database.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL(
                """CREATE TRIGGER acceptance_reject_case_update BEFORE UPDATE ON cases
                    BEGIN SELECT RAISE(ABORT, 'synthetic write failure'); END""",
            )
            try {
                enterPlaceImmediatelyBefore("Учебная запись для повтора") {}
                awaitText("Не удалось сохранить изменения. Проверьте свободное место.")
                compose.onNodeWithText("Главная").performClick()
                awaitText("Продолжить дело")
                tap("Продолжить дело")
                awaitText("Обстоятельства")
                tap("Обстоятельства")
                compose.onNodeWithText("Учебная запись для повтора").assertIsDisplayed()
                compose.onNodeWithText("Не удалось сохранить изменения. Проверьте свободное место.")
                    .assertIsDisplayed()
            } finally {
                db.execSQL("DROP TRIGGER acceptance_reject_case_update")
            }
        }
        tap("Повторить сохранение")
        awaitText("Сохранено на устройстве")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Учебная запись для повтора").assertIsDisplayed()
    }

    private fun enterPlaceImmediatelyBefore(value: String, leave: () -> Unit) {
        val setText = checkNotNull(compose.onNodeWithText("Место").fetchSemanticsNode()
            .config[SemanticsActions.SetText].action)
        compose.runOnIdle {
            check(setText(AnnotatedString(value)))
            leave()
        }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
