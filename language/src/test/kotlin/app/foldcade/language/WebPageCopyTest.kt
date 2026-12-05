package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Test

class WebPageCopyTest {
    @Test fun pageTitleDropsOnlyALeadingWww() {
        assertEquals("ppsspp.org", WebPageCopy.titleForHost("www.ppsspp.org"))
        assertEquals("ppsspp.org", WebPageCopy.titleForHost("WWW.ppsspp.org"))
        assertEquals("docs.ppsspp.org", WebPageCopy.titleForHost("docs.ppsspp.org"))
        assertEquals(WebPageCopy.title, WebPageCopy.titleForHost(null))
    }

    @Test fun downloadNoteDropsOnlyTheFinalExtension() {
        assertEquals("Downloading Azahar-Android-2127.1…", WebPageCopy.downloading("Azahar-Android-2127.1.apk"))
        assertEquals("Downloading README…", WebPageCopy.downloading("README"))
        assertEquals("Downloading .nomedia…", WebPageCopy.downloading(".nomedia"))
        assertEquals(
            "Foldcade needs permission to install Azahar-Android-2127.1. On the next screen, turn on Allow from this source, then go back.",
            WebPageCopy.installPermission("Azahar-Android-2127.1.apk"),
        )
    }

    @Test fun unhandledPlayLinksNameGooglePlay() {
        assertEquals(WebPageCopy.noGooglePlay, WebPageCopy.unhandledLink("market", "details"))
        assertEquals(WebPageCopy.noGooglePlay, WebPageCopy.unhandledLink("https", "PLAY.GOOGLE.COM"))
        assertEquals(WebPageCopy.noGooglePlay, WebPageCopy.unhandledLink("unknown", null, "com.android.vending"))
        assertEquals(WebPageCopy.noLinkApp, WebPageCopy.unhandledLink("https", "play.google.com.example.org"))
        assertEquals(WebPageCopy.noLinkApp, WebPageCopy.unhandledLink("mailto", null))
    }

    @Test fun permissionHintsFollowControllerCalibration() {
        val faces = FaceMap.standard()
        assertEquals(
            listOf(HintKey(PromptKey.FaceA, WebPageCopy.allow), HintKey(PromptKey.FaceB, WebPageCopy.notNow)),
            webInstallHints(faces),
        )
    }

    @Test fun keyboardDismissalTakesPrecedenceOverHistory() {
        val faces = FaceMap.standard()
        assertEquals(WebPageCopy.hideKeyboard, webPageHints(faces, canGoBack = true, keyboardVisible = true)[1].label)
        assertEquals(Copy.back, webPageHints(faces, canGoBack = true, keyboardVisible = false)[1].label)
        assertEquals(WebPageCopy.close, webPageHints(faces, canGoBack = false, keyboardVisible = false)[1].label)
    }
}
