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
        assertEquals("Downloading azahar-android-googleplay-2127.1…", WebPageCopy.downloading("azahar-android-googleplay-2127.1.apk"))
        assertEquals("Downloading README…", WebPageCopy.downloading("README"))
        assertEquals("Downloading .nomedia…", WebPageCopy.downloading(".nomedia"))
    }

    @Test fun keyboardDismissalTakesPrecedenceOverHistory() {
        val faces = FaceMap.standard()
        assertEquals(WebPageCopy.hideKeyboard, webPageHints(faces, canGoBack = true, keyboardVisible = true)[1].label)
        assertEquals(Copy.back, webPageHints(faces, canGoBack = true, keyboardVisible = false)[1].label)
        assertEquals(WebPageCopy.close, webPageHints(faces, canGoBack = false, keyboardVisible = false)[1].label)
    }
}
