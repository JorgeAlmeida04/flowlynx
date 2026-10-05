package com.flowlynx.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationRouterTest {

    @Test
    fun plainQuery_usesDuckDuckGoEncoded() {
        assertEquals(
            "https://duckduckgo.com/?q=hello%20world",
            NavigationRouter.resolveNavigationUrl("hello world")
        )
    }

    @Test
    fun singleWord_isSearch() {
        assertEquals(
            "https://duckduckgo.com/?q=hello",
            NavigationRouter.resolveNavigationUrl("hello")
        )
    }

    @Test
    fun bareDomain_navigatesDirectly() {
        assertEquals(
            "https://example.com",
            NavigationRouter.resolveNavigationUrl("example.com")
        )
    }

    @Test
    fun fullHttpsUrl_navigatesDirectly() {
        assertEquals(
            "https://example.com/a",
            NavigationRouter.resolveNavigationUrl("https://example.com/a")
        )
    }

    @Test
    fun httpScheme_preserved() {
        assertEquals(
            "http://example.com",
            NavigationRouter.resolveNavigationUrl("http://example.com")
        )
    }

    @Test
    fun domainWithPathQuery_navigatesDirectly() {
        assertEquals(
            "https://example.com/a?b=1",
            NavigationRouter.resolveNavigationUrl("example.com/a?b=1")
        )
    }

    @Test
    fun emptyInput_returnsNull() {
        assertNull(NavigationRouter.resolveNavigationUrl(""))
        assertNull(NavigationRouter.resolveNavigationUrl("   "))
    }

    @Test
    fun userinfoInHttpsUrl_fallsBackToSearch() {
        val result = NavigationRouter.resolveNavigationUrl("https://user:pass@example.com")
        assertEquals(
            "https://duckduckgo.com/?q=https%3A%2F%2Fuser%3Apass%40example.com",
            result
        )
    }

    @Test
    fun emailLikeInput_fallsBackToSearch() {
        val result = NavigationRouter.resolveNavigationUrl("foo@bar.com")!!
        assertEquals(true, result.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun unsupportedScheme_fallsBackToSearch() {
        val ftp = NavigationRouter.resolveNavigationUrl("ftp://example.com")!!
        assertEquals(true, ftp.startsWith("https://duckduckgo.com/?q="))
        val js = NavigationRouter.resolveNavigationUrl("javascript:alert(1)")!!
        assertEquals(true, js.startsWith("https://duckduckgo.com/?q="))
        val about = NavigationRouter.resolveNavigationUrl("about:blank")!!
        assertEquals(true, about.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun trimsWhitespace() {
        assertEquals(
            "https://example.com",
            NavigationRouter.resolveNavigationUrl("  example.com  ")
        )
    }

    @Test
    fun localhost_navigatesDirectly() {
        assertEquals(
            "https://localhost",
            NavigationRouter.resolveNavigationUrl("localhost")
        )
    }

    @Test
    fun queryEncoding_utf8() {
        assertEquals(
            "https://duckduckgo.com/?q=caf%C3%A9",
            NavigationRouter.resolveNavigationUrl("café")
        )
    }

    @Test
    fun ipv4Valid_navigatesDirectly() {
        assertEquals(
            "https://192.168.0.1",
            NavigationRouter.resolveNavigationUrl("192.168.0.1")
        )
    }

    @Test
    fun ipv4OctetOutOfRange_fallsBackToSearch() {
        val over = NavigationRouter.resolveNavigationUrl("999.999.999.999")!!
        assertEquals(true, over.startsWith("https://duckduckgo.com/?q="))
        val high = NavigationRouter.resolveNavigationUrl("256.1.1.1")!!
        assertEquals(true, high.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun localhostWithPort_navigatesDirectly() {
        assertEquals(
            "https://localhost:8080",
            NavigationRouter.resolveNavigationUrl("localhost:8080")
        )
        assertEquals(
            "https://localhost:3000/path",
            NavigationRouter.resolveNavigationUrl("localhost:3000/path")
        )
    }

    @Test
    fun atInPath_navigatesDirectly() {
        assertEquals(
            "https://example.com/@foo",
            NavigationRouter.resolveNavigationUrl("example.com/@foo")
        )
    }

    @Test
    fun bareUserinfo_fallsBackToSearch() {
        val result = NavigationRouter.resolveNavigationUrl("user:pass@example.com")!!
        assertEquals(true, result.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun trailingDotFqdn_navigatesDirectly() {
        assertEquals(
            "https://example.com.",
            NavigationRouter.resolveNavigationUrl("example.com.")
        )
    }

    @Test
    fun fileScheme_fallsBackToSearch() {
        val result = NavigationRouter.resolveNavigationUrl("file:///etc/hosts")!!
        assertEquals(true, result.startsWith("https://duckduckgo.com/?q="))
    }

    @Test
    fun aboutConfig_routesToEngineConfigPage() {
        assertEquals(
            "chrome://geckoview/content/config.xhtml",
            NavigationRouter.resolveNavigationUrl("about:config")
        )
    }

    @Test
    fun aboutConfig_caseAndWhitespace_routesToEngineConfigPage() {
        assertEquals(
            "chrome://geckoview/content/config.xhtml",
            NavigationRouter.resolveNavigationUrl("  About:Config  ")
        )
        assertEquals(
            "chrome://geckoview/content/config.xhtml",
            NavigationRouter.resolveNavigationUrl("ABOUT:CONFIG")
        )
    }

    @Test
    fun otherInternalPages_keepSearchFallback() {
        val memory = NavigationRouter.resolveNavigationUrl("about:memory")!!
        assertEquals(true, memory.startsWith("https://duckduckgo.com/?q="))
        val chrome = NavigationRouter.resolveNavigationUrl("chrome://geckoview/content/config.xhtml")!!
        assertEquals(true, chrome.startsWith("https://duckduckgo.com/?q="))
        val resource = NavigationRouter.resolveNavigationUrl("resource://android/assets/offline.html")!!
        assertEquals(true, resource.startsWith("https://duckduckgo.com/?q="))
    }
}
