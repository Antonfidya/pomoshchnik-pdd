package ru.p10.pdd.integration

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.p10.pdd.MainActivity
import ru.p10.pdd.ai.AiFailure
import ru.p10.pdd.ai.AiProvider
import ru.p10.pdd.ai.AiQuestion
import ru.p10.pdd.ai.AiReply
import ru.p10.pdd.ai.AiSettings
import ru.p10.pdd.ai.AiSource
import ru.p10.pdd.data.CaseRepository
import ru.p10.pdd.ui.AiTasks
import ru.p10.pdd.ui.PddApp

private const val SYNTHETIC_KEY = "synthetic-test-key-0000000000"

private fun ComposeTestRule.tap(text: String) {
    onNodeWithText(text).performScrollTo().performClick()
}

private fun ComposeTestRule.await(text: String, substring: Boolean = false) {
    waitUntil(15_000) { onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
}

@RunWith(AndroidJUnit4::class)
class OnlineSearchRouteTest {
    @get:Rule(order = 0) val clean = CleanSearchSettings()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun sourceChipsAreVisibleAndTheChoiceIsRemembered() {
        compose.tap("Задать вопрос")
        for (source in listOf("Офлайн", "ИИ", "Интернет")) compose.onNodeWithText(source).assertIsDisplayed()
        compose.onNodeWithText("Офлайн").assertIsSelected()
        compose.onNodeWithText("Найти ответ").assertIsDisplayed()
        compose.tap("Интернет")
        compose.onNodeWithText("Яндекс").assertIsSelected()
        compose.onNodeWithText("Главная").performClick()
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Интернет").assertIsSelected()
    }

    @Test
    fun emptyQuestionShowsHintInsteadOfADeadButton() {
        compose.tap("Задать вопрос")
        compose.tap("Найти ответ")
        compose.onNodeWithText("Напишите вопрос или выберите пример ниже.").assertIsDisplayed()
        compose.onNodeWithText("Результаты", substring = true).assertDoesNotExist()
        compose.tap("Где запрещён обгон?")
        compose.await("Результаты • Офлайн • Где запрещён обгон?")
    }

    @Test
    fun everyExampleFindsATextOnThePhone() {
        val pages = mapOf(
            "Консультант" to listOf("Как оформить ДТП без полиции?", "Что делать, если в ДТП есть пострадавшие?",
                "Какие документы показать инспектору?", "Где запрещён обгон?"),
            "Описать ситуацию" to listOf("Инспектор говорит, что я не уступил дорогу пешеходу",
                "Не был пристёгнут ремень безопасности", "Просят пройти медицинское освидетельствование",
                "Обвиняют в оставлении места ДТП"),
        )
        for ((page, samples) in pages) for (sample in samples) {
            compose.onNodeWithText("Главная").performClick()
            if (page == "Консультант") compose.onNodeWithText(page).performClick()
            else {
                compose.tap("Остановил инспектор")
                compose.tap(page)
            }
            compose.tap(sample)
            compose.waitUntil(15_000) {
                compose.onAllNodesWithText("Открыть источник").fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun offlineSearchFindsOvertakingAndHandsTheSameQuestionToWebAndAi() {
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Ваш вопрос").performTextReplacement("обгон")
        compose.tap("Найти ответ")
        compose.await("ПДД РФ, п. 11.", substring = true)
        compose.await("КоАП РФ, ст. 12.15")
        assertTrue(compose.onAllNodesWithText("Редакция от ", substring = true).fetchSemanticsNodes().isNotEmpty())

        compose.tap("Искать в интернете")
        compose.onNodeWithTag("browser").assertIsDisplayed()
        compose.onNodeWithText("yandex.ru").assertExists()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("browser").assertIsDisplayed()
        compose.onNodeWithText("Закрыть").performClick()
        compose.onNodeWithTag("browser").assertDoesNotExist()
        compose.onNodeWithText("Результаты • Интернет • обгон").assertExists()

        compose.tap("Найти ответ")
        compose.await("Спросить ИИ")
        compose.tap("Спросить ИИ")
        compose.onNodeWithText("Результаты • ИИ • обгон").assertExists()
        compose.onNodeWithText("Подключить ИИ").assertExists()
    }

    @Test
    fun signsAndKoapAreFoundByOrdinaryWords() {
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Ваш вопрос").performTextReplacement("обгон запрещён")
        compose.tap("Найти ответ")
        compose.await("Знаки по этим словам")
        compose.onNodeWithText("3.20. Обгон запрещен").assertExists()
    }

    @Test
    fun withoutADateNothingIsCalledApplicable() {
        compose.onNodeWithTag("action-Справочник").performScrollTo().performClick()
        compose.onNodeWithText("Пункт или слово").performTextReplacement("2.5")
        compose.tap("Найти")
        compose.onNodeWithText("Памятка справочная, применимость не оценивается.", substring = true).assertExists()
        compose.onNodeWithText("входит в проверенный период", substring = true).assertDoesNotExist()
    }

    @Test
    fun aiSettingsOpenFromProfileAndKeepTheKeyHidden() {
        compose.onNodeWithText("Профиль").performClick()
        compose.tap("Подключение ИИ")
        compose.onNodeWithTag("ai.settings").assertIsDisplayed()
        compose.onNodeWithText("Как подключить").assertExists()
        compose.onNode(hasText("Ключ Z.ai") and hasSetTextAction()).assertExists()
        compose.runOnIdle {
            compose.activity.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("", "$SYNTHETIC_KEY\n"))
        }
        compose.tap("Вставить ключ")
        compose.onNodeWithText("Ключ вставлен. Теперь сохраните его.").assertExists()
        val shown = compose.onNodeWithTag("ai.key.ZAI").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("•".repeat(SYNTHETIC_KEY.length), shown)
        compose.tap("Сохранить ключ")
        compose.await("Ключ сохранён")
        assertEquals("", compose.onNodeWithTag("ai.key.ZAI").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        compose.onNodeWithText(SYNTHETIC_KEY).assertDoesNotExist()
        compose.onNodeWithText("Проверить ключ").assertExists()
        compose.onNodeWithText("Как подключить").assertDoesNotExist()
        compose.onNodeWithText("Как получить новый ключ").assertExists()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("ai.settings").assertDoesNotExist()
        compose.onNodeWithText("Подключено: Z.ai").assertExists()

        compose.onNodeWithText("Консультант").performClick()
        compose.onNodeWithText("ИИ").assertIsSelected()

        compose.onNodeWithText("Главная").performClick()
        compose.onNodeWithText("Профиль").performClick()
        compose.tap("Подключение ИИ")
        compose.tap("Удалить ключ")
        compose.await("Ключ удалён с телефона.")
        assertFalse(AiSettings(compose.activity).hasKey(AiProvider.ZAI))
    }

    @Test
    fun ownServiceKeepsItsKeyForOneAddressOnly() {
        compose.onNodeWithText("Профиль").performClick()
        compose.tap("Подключение ИИ")
        compose.tap("Свой ИИ")
        compose.tap("Groq")
        compose.onNodeWithTag("ai.key.CUSTOM").performScrollTo().performTextReplacement(SYNTHETIC_KEY)
        compose.tap("Сохранить")
        compose.await("Ключ сохранён")
        val settings = AiSettings(compose.activity)
        assertEquals("https://api.groq.com/openai/v1", settings.address)
        assertEquals("openai/gpt-oss-120b", settings.model(AiProvider.CUSTOM))
        assertEquals(SYNTHETIC_KEY, settings.key(AiProvider.CUSTOM))

        compose.tap("Kimi")
        compose.tap("Сохранить")
        compose.await("Введите ключ для этого адреса.")
        assertEquals("https://api.groq.com/openai/v1", settings.address)

        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Подключено: Свой ИИ").assertExists()
        compose.onNodeWithText("Главная").performClick()
        compose.tap("Задать вопрос")
        compose.onNodeWithText("получит api.groq.com", substring = true).assertExists()
    }

    @Test
    fun runningAiRequestSurvivesRotationAndIsSentOnce() {
        val answer = CompletableDeferred<AiReply>()
        val asked = mutableListOf<AiQuestion>()
        AiTasks.transport = { _, _, question -> asked += question; answer.await() }
        connectDeepSeek()
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Ваш вопрос").performTextReplacement("Где запрещён обгон?")
        compose.onNodeWithText("получит DeepSeek", substring = true).assertExists()
        compose.runOnIdle { assertTrue(asked.isEmpty()) }
        compose.tap("Найти ответ")
        compose.waitUntil(15_000) { asked.size == 1 }
        compose.onNodeWithText("Отменить").assertExists()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Отменить").assertExists()
        answer.complete(AiReply("## Вывод\n- **Обгон** ограничен", listOf(AiSource("Текст ПДД", "https://pravo.gov.ru/"))))
        compose.await("Обгон ограничен")
        compose.onNodeWithText("Вывод").assertExists()
        compose.onNodeWithText("Сверьте вывод с источниками.").assertExists()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Обгон ограничен").assertExists()
        compose.onNodeWithText("1. Текст ПДД").assertExists()
        compose.runOnIdle {
            assertEquals(1, asked.size)
            assertEquals("Где запрещён обгон?", asked.single().query)
            assertTrue(asked.single().localContext.contains("ПДД РФ, п. 11."))
            assertTrue(asked.single().localContext.length <= 6000)
        }
    }

    @Test
    fun cancelledAndFailedRequestsCanBeRepeated() {
        var attempts = 0
        val hanging = CompletableDeferred<AiReply>()
        AiTasks.transport = { _, _, _ ->
            when (++attempts) {
                1 -> hanging.await()
                2 -> throw AiFailure("Недостаточно средств на балансе сервиса.")
                else -> AiReply("Ответ без ссылок", emptyList())
            }
        }
        connectDeepSeek()
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Ваш вопрос").performTextReplacement("обгон")
        compose.tap("Найти ответ")
        compose.waitUntil(15_000) { attempts == 1 }
        compose.tap("Отменить")
        compose.onNodeWithText("Запрос отменён.").assertExists()
        compose.tap("Повторить")
        compose.await("Недостаточно средств на балансе сервиса.")
        compose.tap("Повторить")
        compose.await("Ответ без ссылок")
        compose.onNodeWithText("Сервис не прислал ссылок", substring = true).assertExists()
    }

    private fun connectDeepSeek() {
        AiSettings(compose.activity).saveKey(AiProvider.DEEPSEEK, SYNTHETIC_KEY)
        compose.activityRule.scenario.recreate()
    }
}

@RunWith(AndroidJUnit4::class)
class ExternalLinksTest {
    @get:Rule(order = 0) val clean = CleanSearchSettings()
    @get:Rule(order = 1) val compose = createComposeRule()

    @Test
    fun withoutAKeyTheQuestionIsCopiedAndTheServiceOpensOutside() {
        val opened = start()
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Ваш вопрос").performTextReplacement("Знак 3.1 & штраф")
        compose.tap("ИИ")
        compose.tap("Найти ответ")
        compose.onNodeWithText("Z.ai не подключён").assertExists()
        compose.runOnIdle { assertTrue(opened.isEmpty()) }
        compose.tap("Скопировать вопрос и открыть Z.ai")
        compose.onNodeWithText("Вопрос скопирован. Вставьте его на открывшемся сайте.").assertExists()
        compose.runOnIdle { assertEquals("chat.z.ai", Uri.parse(opened.single()).host) }
        compose.onNodeWithTag("browser").assertDoesNotExist()
        compose.onNodeWithText("Чат Z.ai").assertDoesNotExist()
        compose.tap("Чат Kimi")
        compose.runOnIdle { assertEquals("www.kimi.com", Uri.parse(opened.last()).host) }
        compose.tap("Подключить ИИ")
        compose.tap("Получить ключ на сайте")
        compose.runOnIdle { assertEquals("z.ai", Uri.parse(opened.last()).host) }
    }

    @Test
    fun missingBrowserIsReported() {
        start(browser = false)
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Ваш вопрос").performTextReplacement("обгон")
        compose.tap("ИИ")
        compose.tap("Найти ответ")
        compose.tap("Скопировать вопрос и открыть Z.ai")
        compose.onNodeWithText("браузера на телефоне нет", substring = true).assertExists()
    }

    @Test
    fun webSearchOpensInsideTheAppOnlyAfterTheTap() {
        val opened = start()
        compose.tap("Задать вопрос")
        compose.onNodeWithText("Ваш вопрос").performTextReplacement("обгон")
        compose.tap("Интернет")
        compose.tap("Google")
        compose.onNodeWithTag("browser").assertDoesNotExist()
        compose.tap("Найти ответ")
        compose.onNodeWithTag("browser").assertIsDisplayed()
        compose.onNodeWithText("Открыть в браузере").performClick()
        compose.runOnIdle {
            val search = Uri.parse(opened.single())
            assertEquals("https", search.scheme)
            assertTrue(search.toString().contains("google"))
        }
        compose.onNodeWithText("Закрыть").performClick()
        assertTrue(compose.onAllNodesWithTag("browser").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Официальные сайты").assertExists()
    }

    private fun start(browser: Boolean = true): List<String> {
        val opened = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                require(browser) { "No browser" }
                opened.add(uri)
            }
        }
        val repository = CaseRepository(InstrumentationRegistry.getInstrumentation().targetContext)
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                PddApp(repository, dialEmergency = { error("Unexpected dial") }) { _, _ -> }
            }
        }
        return opened
    }
}
