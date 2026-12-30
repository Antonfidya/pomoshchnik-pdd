package ru.p10.pdd.integration

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource
import ru.p10.pdd.ui.AiAccess
import ru.p10.pdd.ui.AiTasks

/** Search choices and keys outlive a test, so each one starts and ends with an empty set. */
class CleanSearchSettings : ExternalResource() {
    override fun before() = clear()
    override fun after() = clear()

    private fun clear() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (name in listOf("search", "ai_providers", "search_gateway")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        AiTasks.transport = AiAccess::ask
    }
}
