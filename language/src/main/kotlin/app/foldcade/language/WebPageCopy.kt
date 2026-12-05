package app.foldcade.language

object WebPageCopy {
    const val title = "Web page"
    const val open = "Open"
    const val close = "Close"
    const val browser = "Browser"
    const val noLinkApp = "No app here opens this link."
    const val pageFailed = "Couldn’t open this page."
    const val downloadFailed = "Couldn’t start this download."
    const val installerUnavailable = "Couldn’t open the installer. The file is in Downloads."
    fun downloading(fileName: String): String = "Downloading $fileName"
}

fun webPageHints(faces: FaceMap, canGoBack: Boolean): List<HintKey> = listOf(
    HintKey(promptKeyOf(faces.confirmKey) ?: PromptKey.FaceA, WebPageCopy.open),
    HintKey(promptKeyOf(faces.backKey) ?: PromptKey.FaceB, if (canGoBack) Copy.back else WebPageCopy.close),
    HintKey(actionFaces(faces).optionsGlyph, WebPageCopy.browser),
)
