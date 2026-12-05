package app.foldcade.language

object WebPageCopy {
    const val title = "Web page"
    const val open = "Open"
    const val close = "Close"
    const val hideKeyboard = "Hide keyboard"
    const val browser = "Browser"
    const val noLinkApp = "No app on this device opens this link."
    const val noGooglePlay = "Google Play isn’t on this device."
    const val pageFailed = "Couldn’t open this page."
    const val pageStalled = "This page isn’t loading. Y opens it in the browser."
    const val downloadFailed = "Couldn’t download this file."
    const val downloaded = "Saved to Downloads."
    const val installDenied = "Not allowed. Saved to Downloads."
    const val allowInstalls = "Allow installs?"
    const val allow = "Allow"
    const val notNow = "Not now"
    const val installerUnavailable = "Couldn’t open the installer. The file is in Downloads."

    fun unhandledLink(scheme: String?, host: String?, appPackage: String? = null): String =
        if (scheme.equals("market", ignoreCase = true) || host.equals("play.google.com", ignoreCase = true) ||
            appPackage == "com.android.vending"
        ) noGooglePlay else noLinkApp

    fun titleForHost(host: String?): String = when {
        host.isNullOrEmpty() -> title
        host.startsWith("www.", ignoreCase = true) -> host.drop(4).ifEmpty { title }
        else -> host
    }

    fun downloading(fileName: String): String = "Downloading ${downloadDisplayName(fileName)}…"

    fun installPermission(fileName: String): String =
        "Foldcade needs permission to install ${downloadDisplayName(fileName)}. " +
            "On the next screen, turn on Allow from this source, then go back."

    private fun downloadDisplayName(fileName: String): String =
        fileName.substringBeforeLast('.').ifEmpty { fileName }
}

fun webInstallHints(faces: FaceMap): List<HintKey> = listOf(
    HintKey(promptKeyOf(faces.confirmKey) ?: PromptKey.FaceA, WebPageCopy.allow),
    HintKey(promptKeyOf(faces.backKey) ?: PromptKey.FaceB, WebPageCopy.notNow),
)

fun webPageHints(faces: FaceMap, canGoBack: Boolean, keyboardVisible: Boolean): List<HintKey> = listOf(
    HintKey(promptKeyOf(faces.confirmKey) ?: PromptKey.FaceA, WebPageCopy.open),
    HintKey(promptKeyOf(faces.backKey) ?: PromptKey.FaceB, when {
        keyboardVisible -> WebPageCopy.hideKeyboard
        canGoBack -> Copy.back
        else -> WebPageCopy.close
    }),
    HintKey(actionFaces(faces).optionsGlyph, WebPageCopy.browser),
)
