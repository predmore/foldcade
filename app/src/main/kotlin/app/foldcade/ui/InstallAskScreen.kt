package app.foldcade.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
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
        // Lifted a little: centred by its box, the group reads low under the mark's light top.
        Column(Modifier.offset(y = -OPTICAL_LIFT), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(ART), contentAlignment = Alignment.Center) { AskArt(ask) }
            // The mark's box has room around the drawing, so this leaves about 34dp under the mark itself.
            Spacer(Modifier.height(4.dp))
            BasicText(
                InstallAskCopy.title(ask),
                Modifier.widthIn(max = TEXT_MAX),
                style = style(theme, theme.onBackground, type.heroTitle, display = true).copy(fontWeight = type.strongWeight),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            BasicText(InstallAskCopy.where(ask.screen), Modifier.widthIn(max = TEXT_MAX), style = style(theme, theme.muted, type.heroMeta), maxLines = 1)
            Spacer(Modifier.height(40.dp))
            // A small legend: the keys in one column, right-aligned, and the words on Android's buttons in the next.
            // A's cap has a little margin inside its glyph, so this leaves about 18dp between A and its word.
            Row(horizontalArrangement = Arrangement.spacedBy(KEY_WORD_GAP)) {
                Column(horizontalAlignment = Alignment.End) {
                    LegendCell(Alignment.CenterEnd) {
                        // Pressed one after another, so a quiet › stands between them. No plate: nothing here is
                        // a button or selected, and the keys keep their full contrast on black.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // The D-pad's arms are never held here, so they come by slot, without a held variant.
                            KeyGlyph(themeIconOrNull("button.dpad.down", 128), DPAD)
                            Step()
                            KeyGlyph(themeIconOrNull("button.dpad.right", 128), DPAD)
                            Step()
                            PromptImage(promptGlyph(PromptKey.FaceA), FACE)
                        }
                    }
                    Spacer(Modifier.height(ROW_GAP))
                    // B ends where A does, the other face button.
                    LegendCell(Alignment.CenterEnd) { PromptImage(promptGlyph(PromptKey.FaceB), FACE) }
                }
                Column {
                    LegendCell(Alignment.CenterStart) {
                        BasicText(InstallAskCopy.confirm(ask), style = style(theme, theme.onBackground, type.dialogTitle)
                            .copy(fontWeight = type.strongWeight, textAlign = TextAlign.Start), maxLines = 1)
                    }
                    Spacer(Modifier.height(ROW_GAP))
                    LegendCell(Alignment.CenterStart) {
                        // Quieter than the confirm, never so dim it reads as disabled.
                        BasicText(InstallAskCopy.cancel, style = style(theme, theme.onBackground.copy(alpha = CANCEL_ALPHA), type.dialogTitle)
                            .copy(textAlign = TextAlign.Start), maxLines = 1)
                    }
                }
            }
            // The legend's cells are as tall as the D-pad, so this leaves about 24dp under B itself.
            Spacer(Modifier.height(18.dp))
            // Narrower than the title, and wrapped into lines of even length when it needs two.
            BasicText(InstallAskCopy.note, Modifier.widthIn(max = NOTE_MAX),
                style = style(theme, theme.muted, type.dialogBody).copy(lineBreak = LineBreak.Heading), maxLines = 2)
        }
    }
}

/** One cell of the legend, as tall as the D-pad, so each key and its word share a line. */
@Composable
private fun LegendCell(alignment: Alignment, content: @Composable () -> Unit) {
    val scale = LocalFoldTheme.current.theme.style.metrics.glyphScale
    Box(Modifier.height(DPAD * scale), contentAlignment = alignment) { content() }
}

/**
 * › between two keys pressed in turn, drawn rather than typed: the font's › is a speck beside
 * the keys at any text size that fits the row. About half as tall as A, in the muted ink.
 */
@Composable
private fun Step() {
    val theme = LocalFoldTheme.current.theme
    val scale = theme.style.metrics.glyphScale
    val path = remember { Path() }
    Canvas(Modifier.padding(horizontal = STEP_GAP).size(STEP_W * scale, STEP_H * scale)) {
        val stroke = STEP_STROKE.toPx() * scale
        val inset = stroke / 2f
        path.reset()
        path.moveTo(inset, inset)
        path.lineTo(size.width - inset, size.height / 2f)
        path.lineTo(inset, size.height - inset)
        drawPath(path, theme.muted, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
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
private fun KeyGlyph(icon: ThemeIconPainter?, size: Dp) {
    icon ?: return
    val theme = LocalFoldTheme.current.theme
    Image(icon.painter, null, Modifier.size(size * theme.style.metrics.glyphScale), colorFilter = icon.requestedTint(theme.onBackground))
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
private val OPTICAL_LIFT = 12.dp

/** The D-pad drawn this large lights an arm about 14dp wide. */
private val DPAD: Dp = 60.dp

/** A and B a little smaller, so their round caps match the cross's reach. */
private val FACE: Dp = 52.dp
private val KEY_WORD_GAP = 14.dp
private val STEP_GAP = 8.dp
private val STEP_W = 10.dp
private val STEP_H = 20.dp
private val STEP_STROKE = 3.dp
/** Narrower than the title, so the note never reads as the widest line; it wraps into two even ones. */
private val NOTE_MAX = 340.dp

/** With the glyphs' own margins, about 18dp between the rows' keys. */
private val ROW_GAP = 8.dp
private const val CANCEL_ALPHA = 0.7f
