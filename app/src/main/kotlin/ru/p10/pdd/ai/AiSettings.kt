package ru.p10.pdd.ai

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import ru.p10.pdd.data.CaseCipher

/** Ключи хранятся зашифрованными, каждый привязан к своему сервису, и обратно в интерфейс не отдаются. */
internal class AiSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ai_providers", Context.MODE_PRIVATE)

    fun configured(): List<AiProvider> = AiProvider.entries.filter(::hasKey)

    fun hasKey(provider: AiProvider): Boolean = prefs.contains(keyName(provider)) &&
        (provider != AiProvider.CUSTOM || address.isNotEmpty() && model(provider).isNotEmpty())

    /** Адрес «Своего ИИ». */
    val address: String get() = prefs.getString("address", null).orEmpty()

    /** Ключ привязан к адресу: на другой адрес приложение его не отправит. */
    fun saveCustom(address: String, model: String, key: String) {
        val target = cleanAddress(address)
        val chosen = cleanModel(model)
        require(key.isNotEmpty() || prefs.contains(keyName(AiProvider.CUSTOM)) && target == this.address) {
            "Введите ключ для этого адреса."
        }
        val old = this.address
        prefs.edit(commit = true) { putString("address", target) }
        if (key.isNotEmpty()) try {
            saveKey(AiProvider.CUSTOM, key)
        } catch (invalid: IllegalArgumentException) {
            prefs.edit(commit = true) { putString("address", old) }
            throw invalid
        }
        saveModel(AiProvider.CUSTOM, chosen)
    }

    fun saveKey(provider: AiProvider, key: String) {
        val secret = cleanKey(key)
        val saved = runCatching {
            val encrypted = CaseCipher.encrypt(secret.encodeToByteArray(), binding(provider))
            prefs.edit().putString(keyName(provider), Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()
        }.getOrDefault(false)
        require(saved) { "Не удалось сохранить ключ. Повторите." }
    }

    fun removeKey(provider: AiProvider) = prefs.edit { remove(keyName(provider)) }

    fun model(provider: AiProvider): String =
        prefs.getString("model_${provider.name}", null) ?: provider.models.firstOrNull()?.id.orEmpty()

    fun saveModel(provider: AiProvider, id: String) {
        val model = cleanModel(id)
        prefs.edit { putString("model_${provider.name}", model) }
    }

    var preferred: AiProvider
        get() = AiProvider.entries.firstOrNull { it.name == prefs.getString("preferred", null) }
            ?: configured().firstOrNull() ?: AiProvider.ZAI
        set(value) = prefs.edit { putString("preferred", value.name) }

    /** Только для запроса к самому провайдеру. */
    internal fun key(provider: AiProvider): String {
        val stored = prefs.getString(keyName(provider), null)
            ?: throw AiFailure("Добавьте ключ ${provider.title} в Профиле.")
        return runCatching {
            cleanKey(CaseCipher.decrypt(Base64.decode(stored, Base64.NO_WRAP), binding(provider)).decodeToString())
        }.getOrNull() ?: throw AiFailure("Сохранённый ключ ${provider.title} не читается. Введите его заново в Профиле.")
    }

    private fun keyName(provider: AiProvider) = "key_${provider.name}"
    private fun binding(provider: AiProvider) =
        "ai-key:${provider.name}" + if (provider == AiProvider.CUSTOM) ":$address" else ""
}
