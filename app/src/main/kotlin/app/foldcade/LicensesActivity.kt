package app.foldcade

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.foldcade.language.LicenseCopy
import app.foldcade.language.Meaning
import app.foldcade.language.PanelKeyActivity
import app.foldcade.language.PromptKey
import app.foldcade.language.Theme
import app.foldcade.language.licensesHints
import app.foldcade.language.noticeBlocks
import app.foldcade.language.promptKeyOf
import app.foldcade.ui.LocalFoldTheme
import app.foldcade.ui.menuFade
import app.foldcade.ui.PageHeader
import app.foldcade.ui.control
import app.foldcade.ui.SETTINGS_PAGE_H
import app.foldcade.ui.SETTINGS_PAGE_V
import app.foldcade.ui.settingsCard

/** Asset names for the source notices packaged by packageLicenses. */
internal const val FOLDCADE_LICENSE_ASSET = "Foldcade_LICENSE.txt"
internal const val MUSESCORE_LICENSE_ASSET = "MuseScore_General_License.md"
internal const val ZSTD_LICENSE_ASSET = "zstd_LICENSE.md"

/**
 * Foldcade and MuseScore General MIT notices, then zstd-jni's and Zstandard's BSD notices.
 * Back returns to the left panel.
 * Keys stay on [PanelKeyActivity], so this screen does not name key codes.
 */
class LicensesActivity : NoticeScrollActivity() {
    private var handle: (Meaning, Int) -> Unit = { meaning, _ ->
        if (meaning == Meaning.Back) finish()
    }

    override fun pickerIsFocused(): Boolean = true

    /** The player's own Confirm and Back, as Home reads them, so the Back the header names is the one that closes. */
    override fun faceMap(): app.foldcade.language.FaceMap = (application as FoldcadeApp).shell.model.faceMap

    override fun companionTitle(): String = LicenseCopy.title

    override fun companionHints(): List<app.foldcade.language.HintKey> = licensesHints(faceMap())

    override fun onMeaning(meaning: Meaning) = handle(meaning, 0)
    override fun onMeaningRepeated(meaning: Meaning, repeatCount: Int) = handle(meaning, repeatCount)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val foldcadeNotice = assets.open(FOLDCADE_LICENSE_ASSET).bufferedReader().use { it.readText() }
        val museScoreNotice = assets.open(MUSESCORE_LICENSE_ASSET).bufferedReader().use { it.readText() }
        val zstdNotice = assets.open(ZSTD_LICENSE_ASSET).bufferedReader().use { it.readText() }
        val notice = "Foldcade\n\n${foldcadeNotice.trim()}\n\n${museScoreNotice.trim()}\n\n$zstdNotice"
        val app = application as FoldcadeApp
        val paint = app.paintFor(app.shell.model.themeIndex)
        val theme = paint.theme
        setContent {
            val scroll = rememberScrollState()
            val scale = theme.motion.animatorScale(LocalContext.current.contentResolver)
            val step = controllerScroll(scroll, theme, scale)
            SideEffect {
                handle = { meaning, repeatCount ->
                    when (meaning) {
                        Meaning.Back -> finish()
                        Meaning.MoveDown -> step(1, repeatCount)
                        Meaning.MoveUp -> step(-1, repeatCount)
                        else -> Unit
                    }
                }
            }
            val back = promptKeyOf(app.shell.model.faceMap.backKey) ?: PromptKey.FaceB
            // The theme's own key glyphs and card, as Settings draws them.
            CompositionLocalProvider(LocalFoldTheme provides paint) {
                NoticePage(theme = theme, title = LicenseCopy.title, notice = notice, scroll = scroll, back = back, onBack = ::finish)
            }
        }
        hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        (application as FoldcadeApp).let {
            it.settingsPageActivity = this
            it.noteSettingsPage(this)
        }
    }

    override fun onStop() {
        (application as FoldcadeApp).settingsPageCovered(this)
        super.onStop()
    }

    override fun onDestroy() {
        (application as FoldcadeApp).let { if (it.settingsPageActivity === this) it.settingsPageActivity = null }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }
}

/**
 * Settings' shell: Back's pill over one card, as tall as the page, that the controller can scroll.
 * The notices wrap to the card ([noticeBlocks]); a bar in the card's gutter shows how far down
 * the page is and that there is more.
 */
@Composable
internal fun NoticePage(
    theme: Theme,
    title: String,
    notice: String,
    scroll: ScrollState,
    back: PromptKey,
    onBack: () -> Unit,
    smallLine: String? = null,
    topInset: Dp = 0.dp,
) {
    val blocks = remember(notice) { noticeBlocks(notice) }
    Column(
        Modifier
            .fillMaxSize()
            .background(theme.background)
            .padding(horizontal = SETTINGS_PAGE_H, vertical = SETTINGS_PAGE_V),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        PageHeader(theme, back, title, onBack)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .settingsCard(theme)
                .padding(start = 28.dp, end = 14.dp),
        ) {
            Column(
                Modifier.fillMaxSize()
                    .padding(top = topInset, end = 22.dp)
                    .then(if (topInset > 0.dp) Modifier.menuFade(scroll, fade = topInset) else Modifier)
                    .verticalScroll(scroll)
                    .padding(top = 24.dp - topInset, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                blocks.forEachIndexed { index, block ->
                    // Each version after the first starts below a rule, so its sections read as its own.
                    if (block.level == 2 && index > 0) Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(1.dp).background(theme.muted.copy(alpha = 0.3f)))
                    // A section inside one version is bold body text, a step under the version's heading.
                    val major = block.heading && block.level <= 2
                    BasicText(
                        text = block.text,
                        style = TextStyle(
                            color = if (block.text == smallLine) theme.muted else theme.onBackground,
                            fontFamily = if (major) theme.displayFont else theme.font,
                            fontSize = if (major) theme.style.type.dialogTitle else if (block.text == smallLine) theme.style.type.hint else theme.style.type.dialogBody,
                            fontWeight = if (block.heading) theme.style.type.strongWeight else theme.style.type.bodyWeight,
                        ),
                    )
                }
            }
            ScrollBar(theme, scroll, Modifier.align(Alignment.CenterEnd).padding(vertical = 24.dp))
        }
    }
}

/** The strip bar's look, standing up: the track muted, the thumb as tall as the share of the page in view. */
@Composable
private fun ScrollBar(theme: Theme, scroll: ScrollState, modifier: Modifier) {
    if (scroll.maxValue <= 0 || scroll.viewportSize <= 0) return
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxHeight().width(with(density) { theme.style.tile.stripPx.toDp() })) {
        val total = (scroll.maxValue + scroll.viewportSize).toFloat()
        val thumb = maxHeight * (scroll.viewportSize / total)
        Box(Modifier.fillMaxSize().background(theme.muted.copy(alpha = theme.style.tile.stripAlpha), theme.style.shape.control()))
        Box(
            Modifier
                .graphicsLayer { translationY = (maxHeight - thumb).toPx() * (scroll.value.toFloat() / scroll.maxValue) }
                .fillMaxWidth()
                .height(thumb)
                .background(theme.onBackground, theme.style.shape.control()),
        )
    }
}
