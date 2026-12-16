package app.foldcade.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.foldcade.FoldcadeApp
import app.foldcade.R
import app.foldcade.language.Effect
import app.foldcade.language.HintKey
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.PromptKey
import app.foldcade.language.SaveSetupCopy
import app.foldcade.language.SaveSetupPage
import app.foldcade.language.SaveProtectionCopy
import app.foldcade.language.SetupStatus
import app.foldcade.language.SetupStep
import app.foldcade.language.SetupTile
import app.foldcade.language.Theme
import app.foldcade.language.actionFaces
import app.foldcade.language.promptKeyOf
import app.foldcade.language.saveSetupActions
import app.foldcade.language.saveSetupFinished
import app.foldcade.language.saveSetupShowsEnd
import app.foldcade.language.saveSetupPause
import app.foldcade.language.savesDue
import app.foldcade.language.savesRest
import app.foldcade.language.saveSetupResting
import app.foldcade.language.saveSetupTiles
import app.foldcade.language.setupStatus
import app.foldcade.language.SAVE_SETUP_COLUMNS
import app.foldcade.language.numberedSteps
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Set up saves across both screens: the top shows the focused emulator large with its one step
 * and the buttons for it; the bottom is the strip of tiles under the page's head. [page] may be
 * the page as it was while it fades away; the tiles are always read from the model as it is.
 */
@Composable
internal fun SaveSetupTop(app: FoldcadeApp, page: SaveSetupPage, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    BoxWithConstraints(Modifier.fillMaxSize().background(theme.background).padding(horizontal = TOP_EDGE_H, vertical = TOP_EDGE_V)) {
        // On a square panel the large icon otherwise takes most of the width and clips the instructions.
        Showcase(app, page, screen, compact = maxWidth < maxHeight * 1.35f, scale = scale, dispatch = dispatch, modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun SaveSetupBottom(app: FoldcadeApp, page: SaveSetupPage, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    AdvanceAfterCheck(app, scale)
    Column(Modifier.fillMaxSize().background(theme.background).padding(horizontal = EDGE_H, vertical = EDGE_V)) {
        Head(app, page, screen, scale, dispatch)
        Grid(app, page, scale, Modifier.weight(1f).fillMaxWidth())
    }
}

/**
 * A game holds the other screen: the head, the showcase in one full-width column so the
 * emulator's own how-to keeps the width to read, and a short strip without names, on the one
 * screen there is. The focused tile's name is in the showcase.
 */
@Composable
internal fun SaveSetupSingle(app: FoldcadeApp, page: SaveSetupPage, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    AdvanceAfterCheck(app, scale)
    Column(
        Modifier.fillMaxSize().background(theme.background).padding(horizontal = EDGE_H, vertical = COMPACT_EDGE_V),
        verticalArrangement = Arrangement.spacedBy(COMPACT_GAP),
    ) {
        Head(app, page, screen, scale, dispatch)
        Showcase(app, page, screen, compact = true, scale = scale, dispatch = dispatch, modifier = Modifier.weight(1f).fillMaxWidth())
        Strip(app, page, COMPACT_ART, labels = false, scale = scale)
    }
}

/**
 * A tile that has just started syncing keeps the focus while its check lands, then the focus
 * glides on to the next that needs you. Drawn by the screen with the strip, so it runs once.
 */
@Composable
private fun AdvanceAfterCheck(app: FoldcadeApp, scale: Float) {
    val motion = LocalFoldTheme.current.theme.motion
    val celebrating = app.shell.model.saveSetup?.celebrating
    val checking = app.shell.model.checkingSaves
    LaunchedEffect(celebrating, checking) {
        val key = celebrating ?: return@LaunchedEffect
        if (checking) return@LaunchedEffect
        val model = app.shell.model
        val tile = model.saveSetup?.let { page -> saveSetupTiles(model, page).firstOrNull { it.key == key } }
        delay((saveSetupPause(tile, motion) * scale).toLong())
        app.shell.advanceSaveSetup(key)
    }
}

/** The page's name with the Back glyph, and how many emulators Home's games play on still need you, the count R1 says. */
@Composable
private fun Head(app: FoldcadeApp, page: SaveSetupPage, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val model = app.shell.model
    val back = promptKeyOf(model.faceMap.backKey) ?: PromptKey.FaceB
    val tiles = saveSetupTiles(model, page)
    val due = savesDue(model, tiles).size
    val rest = savesRest(tiles).size
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier
                .clip(theme.style.shape.control())
                .background(theme.surface)
                .hostPress { dispatch(app.shell.touchSaveSetup(Meaning.Back, screen)) }
                .padding(start = 12.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PromptImage(promptGlyph(back), 32.dp)
            BasicText(SaveSetupCopy.title, style = setupStyle(theme.onBackground, theme.style.type.heroTitle, theme, bold = true, display = true), maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        // With only launch-only emulators there are no tiles, and the head still says what stays here.
        if (tiles.isNotEmpty() || model.savesOnlyHere > 0) {
            // Emulators no game on Home plays on wear their own marks; the head stays quiet about them.
            val onlyHere = model.savesOnlyHere
            val look = when {
                due > 0 || onlyHere > 0 -> StatusLook.NeedsYou
                rest > 0 || tiles.any { !it.findSaves && !it.verified } -> StatusLook.Quiet
                else -> StatusLook.Syncing
            }
            SlideSwap(target = SaveSetupCopy.head(due, rest, tiles.any { it.onHome && !it.findSaves && !it.verified }, onlyHere) to look, scale = scale, distance = 12.dp, vertical = true, direction = { _, _ -> 1 }) { (word, shown) ->
                Chip(word, shown, theme)
            }
        }
    }
}

/**
 * Every tile at once, in lines of [SAVE_SETUP_COLUMNS] under one gliding highlight, so nothing
 * that still needs you is out of sight: eight emulators are two lines of four. More lines take
 * smaller art rather than scroll.
 */
@Composable
private fun Grid(app: FoldcadeApp, page: SaveSetupPage, scale: Float, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val tiles = saveSetupTiles(app.shell.model, page)
    val focus = tiles.indexOfFirst { it.key == page.focus }
    val ring = ringIndex(tiles, page, focus)
    val delays = flipDelays(tiles, (theme.motion.durationSetupStagger * scale).toLong())
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val reach = ringReach()
        val lines = ((tiles.size + SAVE_SETUP_COLUMNS - 1) / SAVE_SETUP_COLUMNS).coerceAtLeast(1)
        val labelHeight = with(LocalDensity.current) { theme.style.type.hint.toDp() } * LABEL_LINE + TILE_LABEL_GAP
        val column = (maxWidth - reach * 2 - TILE_GAP * (SAVE_SETUP_COLUMNS - 1)) / SAVE_SETUP_COLUMNS
        val tall = (maxHeight - reach * 2 - LINE_GAP * (lines - 1)) / lines - labelHeight
        val art = minOf(TILE_ART, column / TILE_WIDTH, tall).coerceAtLeast(COMPACT_ART)
        val slots = rememberSelectionSlots()
        Column(
            Modifier
                .padding(reach)
                .selectionHighlight(slots, ring, ring = true, scale = scale),
            verticalArrangement = Arrangement.spacedBy(LINE_GAP),
        ) {
            tiles.chunked(SAVE_SETUP_COLUMNS).forEachIndexed { line, chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
                    chunk.forEachIndexed { at, tile ->
                        val index = line * SAVE_SETUP_COLUMNS + at
                        StripTile(
                            tile = tile,
                            status = setupStatus(tile, page),
                            focused = index == focus,
                            flipDelay = delays[tile.key] ?: 0L,
                            art = art,
                            label = true,
                            scale = scale,
                            // Art → tile → line → this column: three layouts up, so each line keeps its own height.
                            artModifier = Modifier.selectionSlot(slots, index, depth = GRID_SLOT_DEPTH),
                            modifier = Modifier.width(column).hostPress { app.shell.touchSaveSetupTile(tile.key) },
                        )
                    }
                    // A short last line keeps the columns of the lines above it.
                    repeat(SAVE_SETUP_COLUMNS - chunk.size) { Spacer(Modifier.width(column)) }
                }
            }
        }
    }
}

/**
 * The tiles side by side under one gliding highlight, on the one screen beside a game. The strip never pages: it slides only as
 * far as the focus needs, as the home grid does, and sits centred while every tile fits. Without
 * [labels] each column is just its art, so more fit.
 */
@Composable
private fun Strip(app: FoldcadeApp, page: SaveSetupPage, art: Dp, labels: Boolean, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val model = app.shell.model
    val tiles = saveSetupTiles(model, page)
    val focus = ringIndex(tiles, page, tiles.indexOfFirst { it.key == page.focus }) ?: -1
    val delays = flipDelays(tiles, (theme.motion.durationSetupStagger * scale).toLong())
    BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds()) {
        val reach = ringReach()
        val column = if (labels) art * TILE_WIDTH else art
        val pitch = column + TILE_GAP
        val fits = floor(((maxWidth - reach * 2 + TILE_GAP) / pitch).toDouble()).toInt().coerceAtLeast(1)
        // A plain holder: the first tile shown follows the focus, which already recomposes the strip.
        val first = remember { intArrayOf(0) }
        if (focus >= 0) {
            if (focus < first[0]) first[0] = focus
            if (focus >= first[0] + fits) first[0] = focus - fits + 1
        }
        first[0] = first[0].coerceIn(0, (tiles.size - fits).coerceAtLeast(0))
        val pitchPx = with(LocalDensity.current) { pitch.toPx() }
        val slide = eased(first[0] * pitchPx, theme.motion.durationTravel, scale)
        val slots = rememberSelectionSlots()
        Box(Modifier.fillMaxWidth(), contentAlignment = if (tiles.size <= fits) Alignment.Center else Alignment.CenterStart) {
            Row(
                Modifier
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .graphicsLayer { translationX = -slide.value }
                    .padding(reach)
                    .selectionHighlight(slots, focus.takeIf { it >= 0 }, ring = true, scale = scale),
                horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
            ) {
                tiles.forEachIndexed { index, tile ->
                    StripTile(
                        tile = tile,
                        status = setupStatus(tile, page),
                        focused = index == focus && page.focus != null,
                        flipDelay = delays[tile.key] ?: 0L,
                        art = art,
                        label = labels,
                        scale = scale,
                        artModifier = Modifier.selectionSlot(slots, index, depth = 2),
                        modifier = Modifier.width(column).hostPress { app.shell.touchSaveSetupTile(tile.key) },
                    )
                }
            }
        }
    }
}

/**
 * Where the ring sits: on the focused tile, or on the end on the first one skipped, which any
 * D-pad press reopens ([saveSetupResting]). That tile stays unlit, as the top shows the end.
 */
private fun ringIndex(tiles: List<SetupTile>, page: SaveSetupPage, focus: Int): Int? =
    focus.takeIf { it >= 0 } ?: saveSetupResting(tiles, page)?.let { key -> tiles.indexOfFirst { it.key == key } }?.takeIf { it >= 0 }

/**
 * How long each tile that has just started syncing waits before its badge flips, so checks that
 * land together, as after all-files access finds several folders, flip one after another.
 */
@Composable
private fun flipDelays(tiles: List<SetupTile>, stagger: Long): Map<String, Long> {
    val done = tiles.filter { it.done }.map { it.key }.toSet()
    // Plain holders: read and written only in the pass that draws the strip.
    val seen = remember { arrayOf(done) }
    val delays = remember { mutableMapOf<String, Long>() }
    if (done != seen[0]) {
        tiles.filter { it.done && it.key !in seen[0] }.forEachIndexed { rank, tile -> delays[tile.key] = rank * stagger }
        seen[0] = done
    }
    return delays
}

/** One tile: its lit object on a soft square, its badge, and its [label]. A skipped one rests dimmer; its badge does not. */
@Composable
private fun StripTile(
    tile: SetupTile,
    status: SetupStatus,
    focused: Boolean,
    flipDelay: Long,
    art: Dp,
    label: Boolean,
    scale: Float,
    artModifier: Modifier,
    modifier: Modifier,
) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val lit = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    val lift = bouncy(if (focused) 1f else 0f, scale)
    val dim = eased(if (status == SetupStatus.Skipped) design.setup.skippedAlpha else 1f, theme.motion.durationFocus, scale)
    Column(
        modifier.semantics { contentDescription = tile.label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TILE_LABEL_GAP),
    ) {
        Box(artModifier.size(art), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(design.shape.highlightCornerDp.dp)).background(theme.onBackground.copy(alpha = design.menu.quickTileAlpha)))
            Box(
                Modifier.fillMaxSize().lifted(lit, lift, grow = design.settings.artGrow, rest = design.settings.artRestAlpha).graphicsLayer { alpha = dim.value },
                contentAlignment = Alignment.Center,
            ) { SetupArt(tile, ART_FILL) }
            FlipBadge(tile, status, flipDelay, scale, art * BADGE_SHARE, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp))
        }
        if (label) BasicText(
            tile.label,
            modifier = Modifier.fillMaxWidth().graphicsLayer {
                alpha = dim.value * design.settings.labelRestAlpha.let { it + (1f - it) * lit.value }
            },
            style = setupStyle(theme.onBackground, design.type.hint, theme, bold = true).copy(textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The tile's lit object: the emulator's own, else its launcher icon, and the folder for Find saves. */
@Composable
private fun SetupArt(tile: SetupTile, fill: Float) {
    val theme = LocalFoldTheme.current.theme
    if (tile.findSaves) {
        markGlyph("folder")?.let { MarkIcon(it, fill) }
        return
    }
    val themed = appGlyph(tile.packageName)
    if (themed != null) {
        MarkIcon(themed, fill)
        return
    }
    val icon = launcherIcon(tile.packageName)
    if (icon != null) LauncherImage(icon, contentDescription = null, modifier = Modifier.fillMaxSize(fill))
    else SymbolIcon("emulators", fill * SYMBOL_FILL, theme.onBackground)
}

/**
 * What a status wears: the check in focus once it syncs, the not-syncing cloud in amber while
 * Home's games' saves don't, and nothing for Not set up, so the clouds are exactly the count.
 */
private enum class StatusLook { Syncing, NeedsYou, Quiet }

private fun statusLook(tile: SetupTile, status: SetupStatus): StatusLook = when {
    status == SetupStatus.Syncing -> StatusLook.Syncing
    // Find saves is a shortcut, not a save that fails to sync, so it never wears the amber mark.
    tile.findSaves -> StatusLook.Quiet
    // No game on Home plays on it, so no save is at stake yet: Not set up, without the cloud.
    !tile.onHome -> StatusLook.Quiet
    else -> StatusLook.NeedsYou
}

private fun badgeOf(look: StatusLook, theme: Theme): Pair<Int, Color>? = when (look) {
    StatusLook.Syncing -> R.drawable.ic_badge_check to theme.focus
    StatusLook.NeedsYou -> R.drawable.ic_badge_unsynced to theme.style.colors.attention
    StatusLook.Quiet -> null
}

/** The corner badge. Once the tile starts syncing it turns over like a coin and lands on the check. */
@Composable
private fun FlipBadge(tile: SetupTile, status: SetupStatus, flipDelay: Long, scale: Float, size: Dp, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val motion = theme.motion
    val look = statusLook(tile, status)
    val shown = remember { arrayOf(look) }
    val turn = remember { Animatable(1f) }
    var face by remember { mutableIntStateOf(look.ordinal) }
    LaunchedEffect(look) {
        if (shown[0] == look) return@LaunchedEffect
        val toCheck = look == StatusLook.Syncing
        shown[0] = look
        withContext(SteadyMenu) {
            if (toCheck) delay(flipDelay)
            turn.animateTo(0f, motion.leave(motion.durationFocus, scale))
            face = look.ordinal
            turn.animateTo(1f, motion.playful(motion.durationSelect, scale))
        }
    }
    val (icon, tint) = badgeOf(StatusLook.entries[face], theme) ?: return
    val badge = themeIcon(icon)
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = turn.value
                scaleY = 0.7f + 0.3f * turn.value
            }
            .clip(theme.style.shape.control())
            .background(theme.background.copy(alpha = theme.style.tile.statusBackingAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Image(painter = badge.painter, contentDescription = null, colorFilter = badge.tint(tint), modifier = Modifier.fillMaxSize(BADGE_INK))
    }
}

/** What the top screen shows, and where it sits on the strip, so it slides the way the focus went. */
private data class Subject(val key: String?, val order: Int)

@Composable
private fun Showcase(
    app: FoldcadeApp,
    page: SaveSetupPage,
    screen: HostScreen,
    compact: Boolean,
    scale: Float,
    dispatch: (Effect?) -> Unit,
    modifier: Modifier,
) {
    val model = app.shell.model
    val tiles = saveSetupTiles(model, page)
    val index = tiles.indexOfFirst { it.key == page.focus }
    Box(modifier) {
        SlideSwap(
            target = Subject(page.focus.takeIf { index >= 0 }, if (index >= 0) index else tiles.size),
            scale = scale,
            distance = 40.dp,
            vertical = false,
            direction = { from, to -> to.order.compareTo(from.order) },
            key = { it.key },
        ) { subject ->
            val tile = tiles.firstOrNull { it.key == subject.key }
            when {
                tile != null -> TileShowcase(app, page, tile, screen, compact, scale, dispatch)
                // No emulator to set up, but played games keep saves only here: the end says so, never a blank page.
                saveSetupShowsEnd(tiles, page, model.savesOnlyHere) -> End(app, page, tiles, screen, compact, scale, dispatch)
                // The emulators are still loading, as when the page comes back with a new process.
                else -> Box(Modifier.fillMaxSize())
            }
        }
    }
}

/**
 * The focused tile large: its art and name, how it is doing, its one step, step dots, and the
 * buttons. [compact] stacks it all in one column under a row of small art, name and status.
 */
@Composable
private fun TileShowcase(
    app: FoldcadeApp,
    page: SaveSetupPage,
    tile: SetupTile,
    screen: HostScreen,
    compact: Boolean,
    scale: Float,
    dispatch: (Effect?) -> Unit,
) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val status = setupStatus(tile, page)
    val checking = app.shell.model.checkingSaves
    val celebrating = page.celebrating == tile.key
    val pop = bouncy(if (celebrating) 1f else 0f, scale)
    val popped = Modifier.graphicsLayer {
        val grow = 1f + design.settings.artGrow * pop.value
        scaleX = grow
        scaleY = grow
    }
    val name = @Composable { modifier: Modifier ->
        BasicText(
            tile.label,
            modifier = modifier,
            style = setupStyle(theme.onBackground, design.type.heroTitle, theme, bold = true, display = true),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val chip = @Composable {
        SlideSwap(target = SaveSetupCopy.status(tile, page), scale = scale, distance = 12.dp, vertical = true, direction = { _, _ -> 1 }) { word ->
            Chip(word, statusLook(tile, status), theme)
        }
    }
    // A new step rises in under the last, as the check for the one before lands.
    val words = @Composable {
        SlideSwap(target = tile.step, scale = scale, distance = 24.dp, vertical = true, direction = { _, _ -> 1 }, key = { it?.let(::stepKey) }) { step ->
            StepWords(tile, step, page, compact, checking, scale)
        }
    }
    if (compact) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(COMPACT_GAP, Alignment.CenterVertically)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(COMPACT_MARK).then(popped), contentAlignment = Alignment.Center) { SetupArt(tile, 1f) }
                name(Modifier.weight(1f))
                if (tile.steps.size > 1) StepDots(tile, scale)
                chip()
            }
            words()
            Actions(app, page, screen, scale, dispatch)
        }
        return
    }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TOP_GAP)) {
        // The chip under the name says how it is doing, so the art wears no badge of its own.
        Box(Modifier.fillMaxHeight(design.setup.artShare).aspectRatio(1f).then(popped), contentAlignment = Alignment.Center) {
            SetupArt(tile, 1f)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            name(Modifier)
            chip()
            words()
            if (tile.steps.size > 1) StepDots(tile, scale)
            Actions(app, page, screen, scale, dispatch)
        }
    }
}

/** A step's identity, so the words slide only when the step itself changes, not when its how-to is read again. */
private fun stepKey(step: SetupStep): String = when (step) {
    is SetupStep.Fix -> "fix:${step.incidentId}"
    is SetupStep.Folder -> "folder:${step.playerId}"
    is SetupStep.EdenFolder -> step.playerId
    is SetupStep.Cores -> "cores"
    is SetupStep.InApp -> "app:${step.playerId}:${step.kind}"
    is SetupStep.AllFiles -> "files"
}

/** The step's title and words, and a wrong pick's note, which shares the words' lines. */
@Composable
private fun StepWords(tile: SetupTile, step: SetupStep?, page: SaveSetupPage, compact: Boolean, checking: Boolean, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val note = page.note?.takeIf { it.key == tile.key }?.text
    val shown = presence(note, theme.motion.durationFocus, scale)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SaveSetupCopy.stepTitle(step, tile.label)?.let { title ->
            BasicText(
                title,
                style = setupStyle(theme.onBackground, design.type.dialogTitle, theme, bold = true, display = true),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // The words of the step on its way out stay its own, not the next one's.
        val body = SaveSetupCopy.stepBody(tile.copy(steps = listOfNotNull(step)), checking)
        val steps = numberedSteps(body)
        if (steps != null) NumberedSteps(steps, theme)
        else body?.let {
            BasicText(
                it,
                style = setupStyle(theme.muted, design.type.dialogBody, theme),
                maxLines = (if (compact) COMPACT_BODY_LINES else BODY_LINES) - if (shown.shown != null) NOTE_LINES else 0,
                overflow = TextOverflow.Ellipsis,
            )
        }
        shown.shown?.let { text ->
            BasicText(
                text,
                modifier = Modifier.rise { shown.progress.value },
                style = setupStyle(design.colors.attention, design.type.dialogBody, theme, bold = true),
                maxLines = NOTE_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * An emulator's own how-to, one numbered step a line: the number on a small disc, the words
 * beside it, so a long path through its menus reads one tap at a time.
 */
@Composable
private fun NumberedSteps(steps: List<String>, theme: Theme) {
    val design = theme.style
    Column(verticalArrangement = Arrangement.spacedBy(STEP_GAP)) {
        steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(STEP_DISC).clip(design.shape.control()).background(theme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("${index + 1}", style = setupStyle(theme.onBackground, design.type.hint, theme, bold = true).copy(textAlign = TextAlign.Center), maxLines = 1)
                }
                // A step a line in the hint size, so five of them and the buttons fit at a large font too.
                BasicText(step, style = setupStyle(theme.muted, design.type.hint, theme), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** One dot a step: lit once done, ringed for the one to do now. */
@Composable
private fun StepDots(tile: SetupTile, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val current = tile.steps.indexOfFirst { !it.done }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        tile.steps.forEachIndexed { index, step ->
            val done = eased(if (step.done) 1f else 0f, theme.motion.durationFocus, scale)
            val now = bouncy(if (index == current) 1f else 0f, scale)
            Box(
                Modifier
                    .size(DOT)
                    .graphicsLayer {
                        val grow = 1f + 0.4f * now.value
                        scaleX = grow
                        scaleY = grow
                    }
                    .clip(theme.style.shape.control())
                    .background(androidx.compose.ui.graphics.lerp(theme.muted.copy(alpha = theme.style.settings.labelRestAlpha), theme.focus, done.value)),
            )
        }
    }
}

/** The step's verb with the user's confirm key, then Skip with the bottom key. A tap on either does what its key does. */
@Composable
private fun Actions(app: FoldcadeApp, page: SaveSetupPage, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val model = app.shell.model
    val skipKey = actionFaces(model.faceMap).bottomGlyph
    val hints = saveSetupActions(model, page)
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        hints.forEachIndexed { index, hint ->
            val meaning = if (hint.key == skipKey && index > 0) Meaning.ActivateBottom else Meaning.Activate
            ActionChip(model, hint, primary = index == 0, scale = scale) { dispatch(app.shell.touchSaveSetup(meaning, screen)) }
        }
    }
}

@Composable
private fun ActionChip(model: app.foldcade.language.PickerModel, hint: HintKey, primary: Boolean, scale: Float, onClick: () -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val glyph = promptGlyph(hint.key)
    val held = eased(if (hint.key in model.held) 1f else 0f, theme.motion.durationShort, scale)
    Row(
        Modifier
            .graphicsLayer {
                val press = 1f - theme.style.motion.keySquash * held.value
                scaleX = press
                scaleY = press
            }
            .clip(theme.style.shape.control())
            .then(if (primary) Modifier.background(theme.surface) else Modifier)
            .hostPress(onClick)
            .padding(start = 10.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PromptImage(if (hint.key in model.held) "${glyph}_filled" else glyph, 28.dp)
        BasicText(
            hint.label,
            style = setupStyle(if (primary) theme.onBackground else theme.muted, theme.style.type.menuRow, theme, bold = primary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A word on a soft pill, led by the status badge: Syncing, Needs you, Skipped, 3 to go. */
@Composable
private fun Chip(word: String, look: StatusLook, theme: Theme) {
    val design = theme.style
    val attention = look == StatusLook.NeedsYou
    Row(
        Modifier
            .clip(design.shape.control())
            .background(if (attention) design.colors.attention.copy(alpha = design.dialog.chipStrongAlpha) else theme.surface)
            .padding(start = 10.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        badgeOf(look, theme)?.let { (icon, tint) ->
            val badge = themeIcon(icon)
            Image(badge.painter, contentDescription = null, colorFilter = badge.tint(tint), modifier = Modifier.size(22.dp))
        }
        BasicText(word, style = setupStyle(if (attention) design.colors.attention else theme.onBackground, design.type.hint, theme, bold = true), maxLines = 1)
    }
}

/**
 * Nothing needs you. With every emulator syncing: a large check, All set, and Done. With some
 * skipped, they still do not sync, so the not-syncing cloud, Done for now, and how many.
 */
@Composable
private fun End(
    app: FoldcadeApp,
    page: SaveSetupPage,
    tiles: List<SetupTile>,
    screen: HostScreen,
    compact: Boolean,
    scale: Float,
    dispatch: (Effect?) -> Unit,
) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val landed = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withContext(SteadyMenu) { launch { landed.animateTo(1f, theme.motion.playful(theme.motion.durationSelect, scale)) } }
    }
    val model = app.shell.model
    val due = savesDue(model, tiles).size
    val rest = savesRest(tiles).size
    val onlyHere = model.savesOnlyHere
    val mark = @Composable { modifier: Modifier ->
        Box(
            modifier
                .graphicsLayer {
                    scaleX = landed.value
                    scaleY = landed.value
                }
                .clip(design.shape.control())
                .background(theme.background.copy(alpha = design.tile.statusBackingAlpha)),
            contentAlignment = Alignment.Center,
        ) {
            val (icon, tint) = if (due == 0 && onlyHere == 0 && tiles.any { !it.findSaves && !it.verified }) R.drawable.ic_badge_cloud to theme.muted
                else badgeOf(if (due == 0 && onlyHere == 0) StatusLook.Syncing else StatusLook.NeedsYou, theme)!!
            val badge = themeIcon(icon)
            Image(badge.painter, contentDescription = null, colorFilter = badge.tint(tint), modifier = Modifier.fillMaxSize(BADGE_INK))
        }
    }
    val title = @Composable {
        BasicText(if (onlyHere == 0 && tiles.any { it.done && !it.findSaves && !it.verified }) SaveProtectionCopy.folderSet else SaveSetupCopy.endTitle(due, rest, onlyHere), style = setupStyle(theme.onBackground, design.type.heroTitle, theme, bold = true, display = true), maxLines = 1)
    }
    val body = @Composable {
        (SaveSetupCopy.endBody(due, rest, model.savesOnlyHereGames) ?: SaveProtectionCopy.foldersSet.takeIf { tiles.any { it.done && !it.findSaves && !it.verified } })?.let {
            BasicText(it, style = setupStyle(theme.muted, design.type.dialogBody, theme), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    if (compact) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(COMPACT_GAP, Alignment.CenterVertically)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                mark(Modifier.size(COMPACT_MARK))
                title()
            }
            body()
            Actions(app, page, screen, scale, dispatch)
        }
        return
    }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TOP_GAP)) {
        mark(Modifier.fillMaxHeight(design.setup.artShare * ALL_SET_SHARE).aspectRatio(1f))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            title()
            body()
            Actions(app, page, screen, scale, dispatch)
        }
    }
}

private fun setupStyle(color: Color, size: TextUnit, theme: Theme, bold: Boolean = false, display: Boolean = false): TextStyle = TextStyle(
    color = color,
    fontSize = size,
    fontFamily = if (display) theme.displayFont else theme.font,
    fontWeight = if (bold) theme.style.type.strongWeight else theme.style.type.bodyWeight,
)

/**
 * The bottom screen is about 538 × 468dp: four tiles of 92dp fit across it with their names,
 * and two lines of them under the head, about 250dp with the ring's reach.
 */
private val EDGE_H = 24.dp
private val EDGE_V = 16.dp
private val TILE_ART = 92.dp
private val TILE_GAP = 8.dp
private val TILE_LABEL_GAP = 4.dp
private val LINE_GAP = 14.dp
/** How far a grid tile's art sits below the highlighted column: its tile, then its line. The strip has no line. */
private const val GRID_SLOT_DEPTH = 3
/** A label's line, as a share of its font size. */
private const val LABEL_LINE = 1.4f

/** A tile's column is wider than its art, so a name like DuckStation fits under it. */
private const val TILE_WIDTH = 1.22f
private const val BADGE_SHARE = 0.3f
private const val BADGE_INK = 0.74f
private const val ART_FILL = 0.84f
private const val SYMBOL_FILL = 0.62f
private val DOT = 10.dp
private val STEP_DISC = 22.dp
private val STEP_GAP = 4.dp

/** The top screen, about 833 × 468dp, keeps the Saves page's margins. Nothing on it scrolls. */
private val TOP_EDGE_H = 40.dp
private val TOP_EDGE_V = 24.dp
private val TOP_GAP = 32.dp
private const val BODY_LINES = 6
private const val NOTE_LINES = 2
private const val ALL_SET_SHARE = 0.72f

/**
 * One screen beside a game, 538 or 833 × 468dp, in one 490dp column: head 54, small art row 44,
 * step title 27, six lines of words 132, buttons 44, and a strip of 52dp art with no names, 76
 * with its ring, so seven tiles fit without sliding. About 447dp with the gaps.
 */
private val COMPACT_EDGE_V = 12.dp
private val COMPACT_GAP = 10.dp
private val COMPACT_MARK = 44.dp
private val COMPACT_ART = 52.dp
private const val COMPACT_BODY_LINES = 6
