package ru.p10.pdd.ai

import java.io.IOException
import java.net.URI

/** Первая модель списка используется по умолчанию. */
internal enum class AiProvider(
    val title: String, val price: String, val note: String, val site: String, val keyPage: String, val models: List<AiModel>,
) {
    ZAI(
        "Z.ai", "Есть бесплатная модель",
        "Дневной лимит бесплатной модели сервис не публикует. Если он ответит «Лимит», подождите минуту. " +
            "В интернете модели не ищут и отвечают по законам, сохранённым на телефоне.",
        "https://chat.z.ai/", "https://z.ai/manage-apikey/apikey-list",
        listOf(
            AiModel(ZAI_FREE_MODEL, "GLM-4.7 Flash — бесплатно"),
            AiModel("glm-5.3-flash", "GLM-5.3 Flash — платно, недорого"),
        ),
    ),
    GIGACHAT(
        "GigaChat", "Есть бесплатный лимит",
        "Российский сервис Сбера. Вставьте «Ключ авторизации» из проекта GigaChat API, а не Client Secret. " +
            "Лимит и цены смотрите на сайте. В интернете модели не ищут и отвечают по законам, сохранённым на телефоне.",
        "https://giga.chat/", "https://developers.sber.ru/studio/",
        listOf(
            AiModel("GigaChat-3-Ultra", "GigaChat 3 Ultra — только в бесплатном лимите"),
            AiModel("GigaChat-2-Max", "GigaChat 2 Max"),
            AiModel("GigaChat-2-Pro", "GigaChat 2 Pro"),
            AiModel("GigaChat-2", "GigaChat 2 — самая экономная"),
        ),
    ),
    OPENROUTER(
        "OpenRouter", "Бесплатно до 50 вопросов в день",
        "Бесплатные модели работают без карты. В интернете они не ищут и отвечают по законам, сохранённым на телефоне.",
        "https://openrouter.ai/chat", "https://openrouter.ai/settings/keys",
        listOf(
            AiModel("z-ai/glm-5.3:free", "GLM 5.3 — бесплатно"),
            AiModel("nvidia/nemotron-3-ultra-550b-a55b:free", "Nemotron 3 Ultra — бесплатно"),
            AiModel(OPENROUTER_FREE_MODEL, "Любая бесплатная"),
            AiModel("openrouter/auto", "Автовыбор с поиском в интернете — платно"),
        ),
    ),
    OPENAI(
        "ChatGPT", "Платно", "Подписка ChatGPT ключ не заменяет: запросы оплачиваются отдельно.",
        "https://chatgpt.com/", "https://platform.openai.com/api-keys",
        listOf(
            AiModel("gpt-6.1-terra", "GPT-6.1 Terra — основная"),
            AiModel("gpt-6-luna", "GPT-6 Luna — дешевле"),
            AiModel("gpt-6.2-sol", "GPT-6.2 Sol — для сложных вопросов"),
        ),
    ),
    DEEPSEEK(
        "DeepSeek", "Платно, недорого",
        "Ключ заработает после пополнения баланса. Чат на сайте DeepSeek бесплатный, для него ключ не нужен.",
        "https://chat.deepseek.com/", "https://platform.deepseek.com/api_keys",
        listOf(
            AiModel(DEEPSEEK_WEB_MODEL, "DeepSeek V4 Pro — ищет в интернете"),
            AiModel("deepseek-flash", "DeepSeek Flash — без поиска в интернете"),
        ),
    ),
    PERPLEXITY(
        "Perplexity", "Платно", "Подписка Perplexity ключ не заменяет: запросы оплачиваются отдельно.",
        "https://www.perplexity.ai/", "https://www.perplexity.ai/settings/api",
        listOf(
            AiModel("openai/gpt-6-luna", "GPT-6 Luna — основная"),
            AiModel("openai/gpt-6.2-sol", "GPT-6.2 Sol — для сложных вопросов"),
        ),
    ),

    /** Адрес, модель и ключ вводит сам пользователь. */
    CUSTOM(
        "Свой ИИ", "Groq, Kimi и другие",
        "Подойдёт сервис, совместимый с OpenAI (chat/completions). Адрес и название модели возьмите в его документации. " +
            "Цену и лимиты смотрите на его сайте.",
        "", "", emptyList(),
    ),
}

/** Как пользователю получить собственный ключ. Последние шаги одинаковы для всех сервисов. */
internal fun keySteps(provider: AiProvider): List<String> = when (provider) {
    AiProvider.GIGACHAT -> listOf(
        "Нажмите «Получить ключ на сайте» и войдите в кабинет Сбера.",
        "Создайте проект GigaChat API для физического лица.",
        "В проекте получите «Ключ авторизации» и скопируйте его. Client Secret не подойдёт.",
    )
    AiProvider.ZAI, AiProvider.OPENROUTER -> listOf(
        "Нажмите «Получить ключ на сайте» и войдите или зарегистрируйтесь.",
        "$CREATE_KEY Для бесплатной модели баланс пополнять не нужно.",
    )
    AiProvider.OPENAI, AiProvider.DEEPSEEK, AiProvider.PERPLEXITY -> listOf(
        "Нажмите «Получить ключ на сайте» и войдите или зарегистрируйтесь.",
        "Пополните баланс в разделе оплаты (Billing). Без денег на балансе ключ не ответит.",
        CREATE_KEY,
    )
    AiProvider.CUSTOM -> listOf(
        "Нажмите готовый адрес ниже или впишите адрес и модель своего сервиса.",
        "Войдите на сайт сервиса. $CREATE_KEY",
    )
} + listOf(
    "Вернитесь сюда и нажмите «Вставить ключ».",
    "Нажмите «${if (provider == AiProvider.CUSTOM) "Сохранить" else "Сохранить ключ"}», затем «Проверить ключ».",
)

private const val CREATE_KEY = "Создайте ключ (Create API key) и сразу скопируйте его: второй раз сервис может его не показать."

/** Готовые адреса для «Своего ИИ». */
internal class AiPreset(val title: String, val address: String, val model: String, val keyPage: String, val note: String)

internal val aiPresets = listOf(
    AiPreset("Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b", "https://console.groq.com/keys",
        "Бесплатно до 100 вопросов в день. Из России сервис может не открыться."),
    AiPreset("Kimi", "https://api.moonshot.ai/v1", "kimi-k3.2-flash", "https://platform.kimi.ai/console/api-keys",
        "Платно: ключ заработает после пополнения от 1 доллара."),
)

/** Сайты, где можно спросить бесплатно и без ключа. Ответ появится там, а не в приложении. */
internal class FreeChat(val title: String, val site: String)

internal val freeChats = listOf(
    FreeChat("DeepSeek", "https://chat.deepseek.com/"),
    FreeChat("Kimi", "https://www.kimi.com/"),
    FreeChat("Z.ai", "https://chat.z.ai/"),
)

/** Единственная модель DeepSeek, которая принимает инструмент web_search. */
internal const val DEEPSEEK_WEB_MODEL = "deepseek-v4-pro"

/** Сам выбирает случайную из доступных бесплатных моделей. */
internal const val OPENROUTER_FREE_MODEL = "openrouter/free"

internal const val ZAI_FREE_MODEL = "glm-4.7-flash"

internal fun isFree(provider: AiProvider, model: String) =
    provider == AiProvider.OPENROUTER && (model.endsWith(":free") || model == OPENROUTER_FREE_MODEL) ||
        provider == AiProvider.ZAI && model == ZAI_FREE_MODEL

internal data class AiModel(val id: String, val title: String)
internal data class AiQuestion(val query: String, val date: String, val document: String, val localContext: String,
    /** Fitting parts of the documents added by the user. */
    val ownDocuments: String = "")
internal data class AiSource(val title: String, val url: String)
internal data class AiReply(val text: String, val sources: List<AiSource>)

/** Сообщение готово для показа: без ключа и без текста ошибки провайдера. */
internal class AiFailure(message: String) : IOException(message)

private val keyPattern = Regex("[\\x21-\\x7E]{16,512}")
private val modelPattern = Regex("[A-Za-z0-9][A-Za-z0-9._:/@-]{0,127}")

internal fun cleanKey(value: String): String = value.trim().also {
    require(it.isNotEmpty()) { "Введите ключ API." }
    require(keyPattern.matches(it)) { "Ключ не похож на настоящий. Скопируйте его целиком, без пробелов и русских букв." }
}

internal fun cleanModel(value: String): String = value.trim().also {
    require(modelPattern.matches(it)) { "Проверьте название модели: латинские буквы, цифры и знаки . _ : / @ -" }
}

/** Адрес без конечного пути: приложение само добавляет chat/completions. */
internal fun cleanAddress(value: String): String {
    val address = value.trim().trimEnd('/').removeSuffix("/chat/completions").trimEnd('/')
    val uri = runCatching { URI(address) }.getOrNull()
    require(address.isNotEmpty()) { "Введите адрес сервиса." }
    require(address.length <= 300 && uri != null && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
        uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
        "Проверьте адрес: он начинается с https:// и не содержит ключа, знаков ? и #."
    }
    return address
}
