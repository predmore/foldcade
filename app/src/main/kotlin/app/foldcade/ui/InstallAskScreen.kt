package app.foldcade.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.foldcade.language.InstallAsk
import app.foldcade.language.InstallAskCopy
import app.foldcade.language.PromptKey
import app.foldcade.language.Theme

/**
 * The screen beside Android's install confirmation. Android's dialog shows no controller focus,
 * so this says what it asks and which keys answer it: down and right reach its confirm button,
 * A presses it, and B cancels. Its keys are Android's, so nothing here is focused or pressed.
 */
@Composable
internal fun InstallAskScreen(ask: InstallAsk) {
    val theme = LocalFoldTheme.current.theme
    val type = theme.style.type
    Box(Modifier.fillMaxSize().background(theme.background.copy(alpha = 1f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(ART), contentAlignment = Alignment.Center) { AskArt(ask) }
            Spacer(Modifier.height(24.dp))
            BasicText(
                InstallAskCopy.title(ask),
                Modifier.widthIn(max = TEXT_MAX),
                style = style(theme, theme.onBackground, type.heroTitle, display = true).copy(fontWeight = type.strongWeight),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            BasicText(
                InstallAskCopy.where(ask.screen),
                Modifier.widthIn(max = TEXT_MAX),
                style = style(theme, theme.muted, type.heroMeta),
                maxLines = 1,
            )
            Spacer(Modifier.height(40.dp))
            // A small legend: the keys in one right-aligned column, what they do in the next.
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                KeyLine(InstallAskCopy.confirm(ask), primary = true) {
                    // The D-pad's arms are never held here, so they come by slot, without a held variant.
                    KeyGlyph(themeIconOrNull("button.dpad.down", 128))
                    KeyGlyph(themeIconOrNull("button.dpad.right", 128))
                    PromptImage(promptGlyph(PromptKey.FaceA), GLYPH)
                }
                KeyLine(InstallAskCopy.cancel, primary = false) { PromptImage(promptGlyph(PromptKey.FaceB), GLYPH) }
            }
        }
    }
}

/** The plugin's mark, as its tile wears it. Foldcade has none, so it wears its own launcher icon. */
@Composable
private fun AskArt(ask: InstallAsk) {
    val theme = LocalFoldTheme.current.theme
    val mark = ask.source.mark.ifBlank { null }
    if (mark != null) {
        markGlyph(mark)?.let { MarkIcon(it, theme.style.hero.markScale) }
        return
    }
    launcherIcon(ask.source.packageName)?.let { LauncherImage(it, contentDescription = null, modifier = Modifier.fillMaxSize(theme.artScale)) }
}

/** A key's glyph by slot, sized and inked as [PromptImage] draws one. */
@Composable
private fun KeyGlyph(icon: ThemeIconPainter?) {
    icon ?: return
    val theme = LocalFoldTheme.current.theme
    Image(icon.painter, null, Modifier.size(GLYPH * theme.style.metrics.glyphScale), colorFilter = icon.requestedTint(theme.onBackground))
}

/**
 * One line of the legend: [keys] pressed in turn, on one plate so they read as one sequence,
 * then the word on Android's button. The plates share a right edge, so the words share a left one.
 */
@Composable
private fun KeyLine(label: String, primary: Boolean, keys: @Composable () -> Unit) {
    val theme = LocalFoldTheme.current.theme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // Room for the longest sequence's plate, three glyphs, so both plates end on one edge.
        Box(Modifier.width(GLYPH * 3 * theme.style.metrics.glyphScale + GLYPH_GAP * 2 + PLATE_PAD * 2), contentAlignment = Alignment.CenterEnd) {
            Row(
                Modifier
                    .background(theme.onBackground.copy(alpha = theme.style.menu.quickTileLitAlpha / 2f), theme.style.shape.control())
                    .padding(horizontal = PLATE_PAD, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(GLYPH_GAP),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                keys()
            }
        }
        BasicText(
            label,
            style = style(theme, if (primary) theme.onBackground else theme.muted, theme.style.type.dialogTitle)
                .copy(fontWeight = if (primary) theme.style.type.strongWeight else theme.style.type.bodyWeight, textAlign = TextAlign.Start),
            maxLines = 1,
        )
    }
}

private fun style(theme: Theme, color: Color, size: TextUnit, display: Boolean = false) = TextStyle(
    color = color,
    fontSize = size,
    fontFamily = if (display) theme.displayFont else theme.font,
    fontWeight = theme.style.type.bodyWeight,
    textAlign = TextAlign.Center,
)

/** The mark's box: half the command center's art, so the question leads. */
private val ART = 104.dp
private val TEXT_MAX = 520.dp
/** Large enough that the D-pad's lit arm reads at a glance. */
private val GLYPH: Dp = 36.dp
private val GLYPH_GAP = 8.dp
private val PLATE_PAD = 10.dp
