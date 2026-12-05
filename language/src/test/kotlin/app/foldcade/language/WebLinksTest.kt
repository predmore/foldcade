package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Test

class WebLinksTest {
    @Test fun webPagesStayInThePageAndAppLinksGoToAndroid() {
        assertEquals(WebLink.Page, webLink("https://example.org/releases"))
        assertEquals(WebLink.Page, webLink("HTTP://example.org/about"))
        assertEquals(WebLink.External, webLink("market://details?id=example.app"))
        assertEquals(WebLink.External, webLink("mailto:maintainer@example.org"))
    }

    @Test fun localAndNonNavigationUrlsAreBlocked() {
        for (url in listOf("file:///sdcard/a", "content://example/a", "javascript:void(0)", "data:text/plain,a", "a/b", "bad scheme:a")) {
            assertEquals(url, WebLink.Blocked, webLink(url))
        }
    }

    @Test fun anApkUrlKeepsItsExtensionWhenServedAsGenericBinary() {
        assertEquals("ppsspp.apk", webDownloadName("ppsspp.bin", "ppsspp.apk"))
        assertEquals("release.APK", webDownloadName("release.APK", "download.apk"))
        assertEquals("release.apk", webDownloadName("download.bin", "folder/release.apk"))
        assertEquals("image.png", webDownloadName("folder\\image.png", "download"))
    }

    @Test fun anIntentCanCarryAnEncodedHttpsFallback() {
        val url = "intent://details?id=example.app#Intent;scheme=market;package=com.android.vending;" +
            "S.browser_fallback_url=https%3A%2F%2Fexample.org%2Fget%3Fq%3Da+b%26id%3D1;end"
        assertEquals(WebLink.AndroidIntent("https://example.org/get?q=a+b&id=1"), webLink(url))
    }

    @Test fun malformedAndNonHttpsIntentFallbacksAreIgnored() {
        for (fallback in listOf("http%3A%2F%2Fexample.org", "javascript%3Avoid(0)", "https%3Aexample.org", "%zz")) {
            assertEquals(WebLink.AndroidIntent(null), webLink("intent://get#Intent;S.browser_fallback_url=$fallback;end"))
        }
        assertEquals(WebLink.AndroidIntent(null), webLink("intent://get#Intent;S.browser_fallback_url=https%3A%2F%2Fexample.org"))
        assertEquals(WebLink.AndroidIntent(null), webLink("intent://get#Intent;SEL;S.browser_fallback_url=https%3A%2F%2Fexample.org;end"))
    }
}
