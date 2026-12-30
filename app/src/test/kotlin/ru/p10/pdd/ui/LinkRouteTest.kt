package ru.p10.pdd.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkRouteTest {
    @Test
    fun onlyHttpsPagesOpenInsideTheApp() {
        for (url in listOf("https://yandex.ru/search/?text=обгон|пдд", "HTTPS://pravo.gov.ru/proxy/ips/?nd=102074277",
            "https://example.org/?file=a.pdf")) assertEquals(url, LinkRoute.PAGE, linkRoute(url))
        for (url in listOf("http://pravo.gov.ru/", "intent://scan/#Intent;scheme=zxing;end", "file:///data/data/ru.p10.pdd/",
            "content://media/1", "javascript:alert(1)", "data:text/html,x", "market://details?id=x", "https:pravo.gov.ru",
            "https://yandex.ru@evil.example/", "https:///path", "about:blank", "")) {
            assertEquals(url, LinkRoute.BLOCKED, linkRoute(url))
        }
    }

    @Test
    fun documentsAndAiSitesLeaveTheApp() {
        for (url in listOf("https://www.mos.ru/files/pdd.PDF#page=51", "https://a.example/b.pdf?x=1", "https://chatgpt.com/",
            "https://platform.openai.com/api-keys", "https://chat.deepseek.com", "https://openrouter.ai/settings/keys",
            "https://www.perplexity.ai/settings/api")) assertEquals(url, LinkRoute.EXTERNAL, linkRoute(url))
        assertEquals(LinkRoute.PAGE, linkRoute("https://notopenai.com/"))
        assertEquals(LinkRoute.SYSTEM, linkRoute("tel:112"))
        assertEquals(LinkRoute.SYSTEM, linkRoute("mailto:info@example.org"))
    }

    @Test
    fun plainAddressIsUpgradedToHttps() {
        assertEquals("https://pravo.gov.ru/a?b=1", secureAddress("http://pravo.gov.ru/a?b=1"))
        assertEquals("intent://x", secureAddress("intent://x"))
    }

    @Test
    fun searchAddressKeepsTheWholeQuestion() {
        val url = webSearchUri("Знак 3.1 & штраф", "2026-12-01", "ПДД РФ", false)
        assertTrue(url.startsWith("https://yandex.ru/search/?text="))
        assertEquals("Знак 3.1 & штраф ПДД РФ 2026-12-01", java.net.URLDecoder.decode(url.substringAfter("text="), "UTF-8"))
        val google = webSearchUri("обгон", "", "", true, SearchEngine.GOOGLE)
        assertTrue(google.startsWith("https://www.google.com/search?q="))
        assertTrue(google.contains("pravo.gov.ru"))
        assertFalse(google.contains(" "))
    }
}
