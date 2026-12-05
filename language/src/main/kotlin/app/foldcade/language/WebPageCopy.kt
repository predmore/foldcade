package app.foldcade.language

object WebPageCopy {
    const val title = "Web page"
    const val open = "Open"
    const val close = "Close"
    const val hideKeyboard = "Hide keyboard"
    const val browser = "Browser"
    const val noLinkApp = "No app here opens this link."
    const val pageFailed = "Couldn’t open this page."
    const val downloadFailed = "Couldn’t download this file."
    const val downloaded = "Downloaded"
    const val installPermission = "Allow Foldcade to install apps, then come back."
    const val installerUnavailable = "Couldn’t open the installer. The file is in Downloads."

    fun titleForHost(host: String?): String = when {
        host.isNullOrEmpty() -> title
        host.startsWith("www.", ignoreCase = true) -> host.drop(4).ifEmpty { title }
        else -> host
    }

    fun downloading(fileName: String): String =
        "Downloading ${fileName.substringBeforeLast('.').ifEmpty { fileName }}…"
}

fun webPageHints(faces: FaceMap, canGoBack: Boolean, keyboardVisible: Boolean): List<HintKey> = listOf(
    HintKey(promptKeyOf(faces.confirmKey) ?: PromptKey.FaceA, WebPageCopy.open),
    HintKey(promptKeyOf(faces.backKey) ?: PromptKey.FaceB, when {
        keyboardVisible -> WebPageCopy.hideKeyboard
        canGoBack -> Copy.back
        else -> WebPageCopy.close
    }),
    HintKey(actionFaces(faces).optionsGlyph, WebPageCopy.browser),
)
