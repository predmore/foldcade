package app.foldcade.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.foldcade.ApkPluginCatalog
import app.foldcade.FoldcadeApp
import app.foldcade.PEANUTS_PLAYER
import app.foldcade.R
import app.foldcade.language.Copy
import app.foldcade.language.Effect
import app.foldcade.language.HostScreen
import app.foldcade.language.PickerModel
import app.foldcade.language.PluginRegistry
import app.foldcade.language.PluginCatalogStatus
import app.foldcade.language.pluginCatalog
import app.foldcade.language.recomp
import app.foldcade.language.Meaning
import app.foldcade.language.recompCanInstall
import app.foldcade.language.recompInstalled
import app.foldcade.language.RecompCopy
import app.foldcade.language.recompMonogram
import app.foldcade.language.recompRelease
import app.foldcade.language.EmulatorAppCopy
import app.foldcade.language.emulatorApp
import app.foldcade.language.emulatorInstalled
import app.foldcade.language.emulatorRelease
import app.foldcade.language.differentKey
import app.foldcade.language.downloadBlocked
import app.foldcade.language.showReleaseHold
import app.foldcade.language.PromptKey
import app.foldcade.language.Row
import app.foldcade.language.SettingsCategory
import app.foldcade.language.SettingsCopy
import app.foldcade.language.SettingsInner
import app.foldcade.language.SettingsPage
import app.foldcade.language.SettingsShelf
import app.foldcade.language.Theme
import app.foldcade.language.TileStatus
import app.foldcade.language.destructive
import app.foldcade.language.emulatorShelf
import app.foldcade.language.menuFit
import app.foldcade.language.promptKeyOf
import app.foldcade.language.rowControl
import app.foldcade.language.rowText
import app.foldcade.language.settingsCategories
import app.foldcade.language.settingsInnerDetail
import app.foldcade.language.settingsInnerRows
import app.foldcade.language.settingsInnerTitle
import app.foldcade.language.settingsRows
import app.foldcade.language.settingsRowCaption
import app.foldcade.language.pluginFacts
import app.foldcade.language.PageFact
import app.foldcade.language.aboutFacts
import app.foldcade.language.AboutCopy
import app.foldcade.language.PluginListing
import app.foldcade.language.PageChip
import app.foldcade.language.pluginListing
import app.foldcade.language.settingsInnerChips
import app.foldcade.language.settingsShown
import app.foldcade.language.shownShelfFirst
import app.foldcade.language.settingsTile
import app.foldcade.language.settingsTileStatus
import app.foldcade.language.settingsTitle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/**
 * Full-screen settings, laid out like Cocoon's: the header over the categories on the left,
 * and the focused category's card on the right, as tall as the page. It replaces the hero
 * while it is open. Each side has one highlight that glides between its rows. The side the
 * D-pad is in wears the focus ring; the other keeps a soft fill on its choice.
 */
@Composable
internal fun SettingsScreen(app: FoldcadeApp, screen: HostScreen, page: SettingsPage, scale: Float, onEffect: (Effect?) -> Unit) {
    val design = LocalFoldTheme.current.theme.style
    val model = app.shell.model
    val theme = LocalFoldTheme.current.theme
    val categories = settingsCategories(model)
    if (categories.isEmpty()) return
    val categoryIndex = page.category.coerceIn(0, categories.lastIndex)
    // The bottom screen is a third narrower. Settings opens there only when a game holds the
    // top, and then the categories are their art alone and the header its button, so the
    // card keeps the width its rows need.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < COMPACT_BELOW
        Row(
            Modifier
                .fillMaxSize()
                .background(theme.background)
                .padding(horizontal = if (compact) 20.dp else SETTINGS_PAGE_H, vertical = SETTINGS_PAGE_V),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp),
        ) {
            // The categories scroll inside the ring's reach on each side, so the art's column adds it.
            Column((if (compact) Modifier.width(COMPACT_COLUMN + ringReach() * 2) else Modifier.weight(0.32f)).fillMaxHeight()) {
                val back = if (model.capturingConfirm) PromptKey.Start else promptKeyOf(model.faceMap.backKey) ?: PromptKey.FaceB
                Header(theme, back, titled = !compact) { onEffect(app.shell.backSettings(screen)) }
                val master = rememberSelectionSlots()
                // Every category fits at rest: the rows give up padding first, as System's do. Should
                // they still not, as at a large font size, the edge with more beyond it fades.
                val categoryScroll = rememberScrollState()
                BoxWithConstraints(Modifier.padding(top = 12.dp).weight(1f).fillMaxWidth()) {
                    val density = LocalDensity.current
                    val fit = with(density) {
                        menuFit(categories.size, constraints.maxHeight - ringReach().roundToPx() * 2, density.density, ROW_GAP.roundToPx())
                    }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .menuFade(categoryScroll)
                            .ringScroll(state = categoryScroll)
                            .selectionHighlight(master, categoryIndex, ring = !page.onRows, scale = scale),
                        verticalArrangement = Arrangement.spacedBy(ROW_GAP),
                    ) {
                        categories.forEachIndexed { index, category ->
                            val selected = index == categoryIndex
                            CategoryRow(
                                title = settingsTitle(category),
                                icon = categoryIcon(category),
                                labelled = !compact,
                                selected = selected,
                                focused = selected && !page.onRows,
                                scale = scale,
                                height = fit.rowHeights.getOrNull(index)?.let { with(density) { it.toDp() } } ?: ROW_HEIGHT,
                                modifier = Modifier.selectionSlot(master, index),
                                onClick = { onEffect(app.shell.touchSettingsCategory(index, screen)) },
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .weight(0.68f)
                    .fillMaxHeight()
                    .settingsCard(theme),
            ) {
                // A new category's card rises in from the way the focus went.
                SlideSwap(
                    target = categories[categoryIndex],
                    scale = scale,
                    distance = 36.dp,
                    vertical = true,
                    direction = { from, to -> to.ordinal.compareTo(from.ordinal) },
                ) { category ->
                    CategoryCard(app, screen, page, category, category == categories[categoryIndex], scale, onEffect)
                }
            }
        }
    }
}

/**
 * A category's card: its shelf of tiles and its rows, or the page one of its tiles opened.
 * A page slides in from the right as a menu level does, and slides back out on the way to its tile.
 */
@Composable
private fun CategoryCard(
    app: FoldcadeApp,
    screen: HostScreen,
    page: SettingsPage,
    category: SettingsCategory,
    current: Boolean,
    scale: Float,
    onEffect: (Effect?) -> Unit,
) {
    val model = app.shell.model
    val inner = if (current) settingsShown(page, model).first.inner else null
    SlideSwap(
        target = inner,
        scale = scale,
        distance = 40.dp,
        vertical = false,
        direction = { from, to -> (if (to != null) 1 else 0).compareTo(if (from != null) 1 else 0) },
    ) { shownInner ->
        val live = current && shownInner == inner
        val rows = shownInner?.let { settingsInnerRows(it, model) } ?: settingsRows(category, model)
        CardRows(
            app = app,
            screen = screen,
            rows = rows,
            inner = shownInner,
            fitRows = category == SettingsCategory.Screens && shownInner == null,
            about = category == SettingsCategory.About && shownInner == null,
            focus = page.row.takeIf { live && page.onRows && it in rows.indices },
            // A card on its way out keeps the strip where it was.
            shelfFirst = if (live) shownShelfFirst(page, model) else 0,
            // The card on its way out takes no taps: its rows are not the page's now.
            interactive = live,
            hint = live && category == SettingsCategory.Personalization && model.capturingConfirm,
            scale = scale,
            onEffect = onEffect,
        )
    }
}

@Composable
private fun CardRows(
    app: FoldcadeApp,
    screen: HostScreen,
    rows: List<Row>,
    inner: SettingsInner?,
    fitRows: Boolean,
    about: Boolean,
    focus: Int?,
    shelfFirst: Int,
    interactive: Boolean,
    hint: Boolean,
    scale: Float,
    onEffect: (Effect?) -> Unit,
) {
    val model = app.shell.model
    val theme = LocalFoldTheme.current.theme
    val dateStyle = app.deviceStatus.status.collectAsStateWithLifecycle().value.dateStyle
    val pausedUntil by app.githubReleaseChecks.pausedUntil.collectAsStateWithLifecycle()
    val pauseTime = pausedUntil.takeIf { it > 0 }?.let(app::githubPauseTime)
    val slots = rememberSelectionSlots()
    val iconSlot = rows.any { !it.settingsTile() && settingsRowIcon(it) != null }
    val labelStyle = style(theme.onBackground, theme.style.type.menuRow, theme, bold = true)
    val tiles = rows.takeWhile { it.settingsTile() }
    val reach = ringReach()
    // A page's head and its facts are pinned: only the rows between them scroll, so neither is ever cut off.
    // About wears the same frame as a plugin's page: what it is on top, the facts below, its actions between.
    val facts = if (about) aboutFacts(android.os.Build.VERSION.RELEASE.orEmpty(), AboutCopy.device(android.os.Build.MANUFACTURER.orEmpty(), android.os.Build.MODEL.orEmpty()))
        else inner?.let { pluginFacts(it, model) }.orEmpty()
    val headPad = Modifier.padding(start = reach + HEADER_INSET, end = reach, top = reach)
    Column(Modifier.fillMaxSize()) {
    if (inner != null) InnerHeader(model, inner, headPad)
    else if (about) PageHead(ShelfArt.App(androidx.compose.ui.platform.LocalContext.current.packageName), AboutCopy.title, model.appVersion, emptyList(), off = false, modifier = headPad)
    if (pauseTime != null && rows.any { row ->
        row.releasePackage()?.let { app.apkPluginCatalogs[it]?.usesGitHubReleaseChecks } == true &&
            (row is Row.SettingsTile || settingsRowCaption(row, model) != null)
    }) {
        BasicText(
            "GitHub is limiting checks. Foldcade will check again at $pauseTime.",
            modifier = Modifier.padding(start = reach + HEADER_INSET, end = reach, top = reach),
            style = style(theme.muted, theme.style.type.hint, theme),
        )
    }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    BoxWithConstraints(
        Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { viewport = it.boundsInWindow(clipBounds = true) },
    ) {
        val density = LocalDensity.current
        // System contracts row padding like the island menus, keeping Layout, Play on and
        // every pending Android permission visible without consuming the focus ring's room.
        val fit = if (fitRows) with(density) {
            menuFit(rows.size, constraints.maxHeight - (ringReach() + CARD_EXTRA).roundToPx() * 2,
                density.density, ROW_GAP.roundToPx())
        } else null
        // A card should fit at rest. One that cannot, as Systems with many systems to choose,
        // fades at the edge with more beyond it, as the categories do, rather than cut a row off.
        val cardScroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxSize()
                .menuFade(cardScroll)
                .ringScroll(extra = CARD_EXTRA, state = cardScroll)
                .selectionHighlight(slots, focus, ring = true, scale = scale),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            // The tiles are one strip, a child of this column, which tells the one highlight where each rests.
            if (tiles.isNotEmpty()) {
                ShelfStrip(
                    tiles = tiles,
                    model = model,
                    focus = focus?.takeIf { it < tiles.size },
                    first = shelfFirst,
                    slots = slots,
                    interactive = interactive,
                    scale = scale,
                    onTap = { index -> onEffect(app.shell.touchSettingsRow(index, screen)) },
                    onScroll = { app.shell.scrollSettingsShelf(it, screen) },
                    modifier = Modifier.padding(bottom = if (SettingsShelf.scrolls(tiles.size)) 0.dp else TILE_BLOCK_GAP),
                )
                if (SettingsShelf.scrolls(tiles.size)) ShelfBar(tiles.size, shelfFirst, scale)
            }
            var previousSystem: String? = null
            var emulatorsHeaded = false
            // Cards whose status doesn't fit beside their whole name. While any does, every card
            // shows its status under its name, so the list reads one way.
            val crowded = remember(rows) { mutableStateMapOf<Row, Boolean>() }
            // Before the cards are measured, a narrow screen starts with them under, so the page
            // doesn't open with statuses on the right and move them a frame later.
            val narrow = LocalConfiguration.current.screenWidthDp < NARROW_CARD_SCREEN_DP
            val statusBelow = if (crowded.isEmpty()) narrow else crowded.values.any { it }
            rows.forEachIndexed { index, row ->
                if (index < tiles.size) return@forEachIndexed
                // The emulator catalog's cards sit under one heading, apart from what is set up above them.
                if (!emulatorsHeaded && (row as? Row.SettingsTile)?.page is SettingsInner.EmulatorApp) {
                    emulatorsHeaded = true
                    ListHeading(EmulatorAppCopy.heading,
                        EmulatorAppCopy.installedCount(model.emulatorApps.count { model.emulatorInstalled(it.packageName) }, model.emulatorApps.size),
                        first = index == tiles.size)
                }
                val recomp = ((row as? Row.SettingsTile)?.page as? SettingsInner.Recomp)?.let { model.recomp(it.packageName) }
                if (recomp != null && recomp.system != previousSystem) {
                    previousSystem = recomp.system
                    val group = model.recomps.filter { it.system == recomp.system }
                    val installed = group.count { model.recompRelease(it.packageName).recompInstalled }
                    ListHeading(recomp.system, "$installed/${group.size} installed", first = true)
                }
                val focused = focus == index
                val parts = rowText(row, model, dateStyle)
                val packageName = row.releasePackage()
                val catalog = packageName?.let { app.apkPluginCatalogs[it] }
                val visibility = watchVisibleRelease(catalog.takeIf { interactive }, pausedUntil, viewport, cardScroll, focus)
                val place = Modifier
                    .fillMaxWidth()
                    .then(visibility)
                    .selectionSlot(slots, index)
                    .keepInView(focused)
                val tap = { onEffect(app.shell.touchSettingsRow(index, screen)) }
                val entry = (row as? Row.SettingsTile)?.page?.let { pluginListing(it, model, dateStyle) }
                if (entry != null) {
                    val status = packageName?.let { model.pluginCatalog(it).status }
                    val missingReleaseStatus = status == PluginCatalogStatus.Unchecked || status == PluginCatalogStatus.Checking ||
                        status == PluginCatalogStatus.Unavailable
                    val quietEntry = if (pauseTime != null && catalog?.usesGitHubReleaseChecks == true && missingReleaseStatus)
                        entry.copy(value = null)
                    else entry
                    PluginListingRow(
                        entry = quietEntry,
                        art = innerArt(row.page, model),
                        experimental = recomp?.experimental == true,
                        statusBelow = statusBelow,
                        onCrowded = { if (crowded[row] != it) crowded[row] = it },
                        focused = focused,
                        scale = scale,
                        modifier = if (interactive) place.press(tap) else place,
                    )
                } else if (row == Row.MusicVolume) {
                    SliderRow(
                        label = parts.label,
                        value = parts.value.orEmpty(),
                        fraction = model.music.volume,
                        focused = focused,
                        interactive = interactive,
                        onStep = tap,
                        onFraction = app.shell::setMusicVolume,
                        modifier = place,
                        scale = scale,
                        labelStyle = labelStyle,
                        icon = settingsRowIcon(row),
                    )
                } else {
                    val linked = (row as? Row.EmulatorRelease)?.let { model.emulatorApp(it.packageName)?.linked } == true
                    val release = (row as? Row.PluginInstall)?.let { model.pluginCatalog(it.packageName) }
                        ?: (row as? Row.RecompRelease)?.let { model.recompRelease(it.packageName) }
                        ?: (row as? Row.EmulatorRelease)?.takeIf { !linked }?.let { model.emulatorRelease(it.packageName) }
                    MenuRow(
                        label = parts.label,
                        icon = if (linked) R.drawable.symbol_external_link
                            else release?.let {
                                if (row is Row.RecompRelease || row is Row.EmulatorRelease) recompReleaseIcon(it) else releaseIcon(it)
                            } ?: settingsRowIcon(row),
                        // A check, download or install under way breathes the row's art, so the row never looks stuck.
                        iconBusy = release?.busy == true,
                        iconSlot = iconSlot,
                        focused = focused,
                        control = rowControl(row, model, parts.value),
                        chord = null,
                        held = model.held,
                        scale = scale,
                        // Remove fills while held, and shakes when let go early, as a download's does.
                        modifier = (if (!interactive) place else if (row.destructive()) place.holdPress(app, index, screen, onEffect) else place.press(tap))
                            .then(holdFeedback(model, row, scale))
                            .then(downloadFill(model, row, scale)),
                        labelStyle = labelStyle,
                        height = fit?.rowHeights?.getOrNull(index)?.let { with(density) { it.toDp() } } ?: ROW_HEIGHT,
                        caption = settingsRowCaption(row, model, dateStyle)
                            ?: pauseTime?.takeIf { catalog?.usesGitHubReleaseChecks == true }?.let {
                                "GitHub limits how often Foldcade can check. Checks resume at $it."
                            },
                    )
                }
            }
            // Calibrating Confirm: what to press, under the row that asked.
            val help = presence(Copy.buttonCalibrationHelp.takeIf { hint }, theme.motion.durationFocus, scale)
            help.shown?.let {
                BasicText(
                    it,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp).rise { help.progress.value },
                    style = style(theme.muted, theme.style.type.hint, theme),
                )
            }
        }
    }
    // What a plugin is, under what it does: facts to read, not rows to pass through.
    if (facts.isNotEmpty()) PluginFacts(facts, Modifier.padding(start = reach, end = reach, bottom = reach))
    }
}

/**
 * A quiet heading over a run of cards, with a count on its right: a recomp system's, or Get
 * emulators under the Emulators shelf. Not a row: the D-pad passes it by. [first] drops the
 * extra room above it where nothing comes before it but the card's own top.
 */
@Composable
private fun ListHeading(title: String, count: String, first: Boolean) {
    val theme = LocalFoldTheme.current.theme
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = if (first) 8.dp else 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val headingStyle = style(theme.muted, theme.style.type.hint, theme, bold = true)
        BasicText(title, style = headingStyle)
        BasicText(count, style = headingStyle)
    }
}

/** A page's head: what it is about, its art larger, and its name. Not a row: the D-pad passes it by. */
@Composable
private fun InnerHeader(model: PickerModel, inner: SettingsInner, modifier: Modifier = Modifier) {
    val off = inner is SettingsInner.Host && model.streamHosts.none { it.key == inner.key && it.paired }
    PageHead(innerArt(inner, model), settingsInnerTitle(inner, model), settingsInnerDetail(inner, model),
        settingsInnerChips(inner, model), off, modifier, recomp = inner is SettingsInner.Recomp)
}

/** A detail page's head, pinned over its rows: its art larger, its name with any chips, and a line about it. */
@Composable
private fun PageHead(
    art: ShelfArt, title: String, detail: String?, chips: List<PageChip>, off: Boolean,
    modifier: Modifier = Modifier, recomp: Boolean = false,
) {
    val theme = LocalFoldTheme.current.theme
    Row(
        modifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(HEADER_ART), contentAlignment = Alignment.Center) {
            TileArt(art, lit = 1f, off = off)
        }
        // The width beside the art, so a long name wraps there and its chip stays inside the card.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // A long name, such as a plugin's or a folder's, takes a second line rather than losing its end.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText(
                    title,
                    modifier = Modifier.weight(1f, fill = false),
                    style = style(theme.onBackground, theme.style.type.dialogTitle, theme, bold = true),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!recomp) chips.forEach { Chip(it) }
            }
            // What the page is about, in a word or two each: a folder's path, its games, its art and info.
            if (recomp && chips.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chips.forEach { Chip(it) }
                    detail?.let {
                        BasicText(it, Modifier.weight(1f), style = style(theme.muted, theme.style.type.hint, theme),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else detail?.let {
                BasicText(it, style = style(theme.muted, theme.style.type.hint, theme),
                    maxLines = if (recomp) 3 else 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A word beside a page's title: Verified with the check in focus ink, or Debug, on a soft pill. */
@Composable
private fun Chip(chip: PageChip) {
    val theme = LocalFoldTheme.current.theme
    if (chip.attention) {
        AttentionBadge(chip.text)
        return
    }
    Row(
        Modifier
            .clip(theme.style.shape.control())
            .background(theme.onBackground.copy(alpha = theme.style.menu.quickTileAlpha))
            .padding(start = if (chip.verified) 8.dp else 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (chip.verified) {
            val check = themeIcon("badge.check", R.drawable.ic_badge_check)
            Image(check.painter, contentDescription = null, colorFilter = check.tint(theme.focus), modifier = Modifier.size(18.dp))
        }
        BasicText(chip.text, style = style(if (chip.verified) theme.onBackground else theme.muted, theme.style.type.hint, theme, bold = true), maxLines = 1)
    }
}

/**
 * A plugin's card on Settings › Plugins: its art, its name over its version, and on the right
 * what needs doing. An update waiting is the one value in focus ink, on a pill, so it reads first.
 */
private fun Row.releasePackage(): String? = when (this) {
    is Row.SettingsTile -> when (val target = page) {
        is SettingsInner.Recomp -> target.packageName
        is SettingsInner.EmulatorApp -> target.packageName
        else -> null
    }
    is Row.PluginInstall -> packageName
    is Row.RecompRelease -> packageName
    is Row.EmulatorRelease -> packageName
    else -> null
}

/** The settings column composes every row. Check only after navigation and scrolling settle. */
@Composable
private fun watchVisibleRelease(
    catalog: ApkPluginCatalog?,
    pausedUntil: Long,
    viewport: Rect,
    scroll: ScrollState,
    focusedRow: Int?,
): Modifier {
    var bounds by remember(catalog) { mutableStateOf(Rect.Zero) }
    val currentViewport by rememberUpdatedState(viewport)
    val currentFocus by rememberUpdatedState(focusedRow)
    val currentCatalog by rememberUpdatedState(catalog)
    val pause = pausedUntil.takeIf { catalog?.usesGitHubReleaseChecks == true } ?: 0L

    fun position(): CatalogBrowsePosition? {
        if (catalog == null || catalog !== currentCatalog || scroll.isScrollInProgress ||
            !releaseRowIntersectsViewport(bounds, currentViewport)) return null
        return CatalogBrowsePosition(scroll.value, currentFocus)
    }

    LaunchedEffect(catalog, pause, scroll) {
        if (catalog == null) return@LaunchedEffect
        snapshotFlow { position() }.checkAfterCatalogSettles { settled ->
            catalog.checkVisibleRelease(cacheOnly = pause > 0, canSend = { position() == settled })
        }
    }
    if (catalog == null) return Modifier
    return Modifier.onGloballyPositioned { bounds = it.boundsInWindow(clipBounds = true) }
}

internal data class CatalogBrowsePosition(val scrollOffset: Int, val focusedRow: Int?)

internal suspend fun Flow<CatalogBrowsePosition?>.checkAfterCatalogSettles(
    check: suspend (CatalogBrowsePosition) -> Unit,
) = collectLatest { position ->
    if (position == null) return@collectLatest
    delay(700)
    check(position)
}

internal fun releaseRowIntersectsViewport(row: Rect, viewport: Rect): Boolean =
    !row.isEmpty && !viewport.isEmpty && row.overlaps(viewport)

@Composable
private fun PluginListingRow(
    entry: PluginListing, art: ShelfArt, focused: Boolean, scale: Float, modifier: Modifier,
    experimental: Boolean = false,
    statusBelow: Boolean = false,
    onCrowded: (Boolean) -> Unit = {},
) {
    val theme = LocalFoldTheme.current.theme
    val lit = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    val lift = bouncy(if (focused) 1f else 0f, scale)
    Row(
        modifier.height(ENTRY_HEIGHT).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(ENTRY_ART).lifted(lit, lift, grow = theme.style.settings.artGrow, rest = theme.style.settings.artRestAlpha), contentAlignment = Alignment.Center) {
            TileArt(art, lit = 1f, off = false)
        }
        val nameStyle = style(theme.onBackground, theme.style.type.menuRow, theme, bold = true)
        val name = @Composable {
            BasicText(
                entry.name,
                modifier = Modifier.graphicsLayer { alpha = theme.style.menu.labelRestAlpha.let { it + (1f - it) * lit.value } },
                style = nameStyle,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // The whole name comes first. The status sits on the right while the name fits beside it,
        // and otherwise under the name, after the card's line, so nothing is cut short on the
        // narrower bottom screen. One crowded card moves every card's status under its name.
        SubcomposeLayout(Modifier.weight(1f)) { constraints ->
            fun width(slot: ListingSlot, content: @Composable () -> Unit) =
                subcompose(slot, content).sumOf { it.maxIntrinsicWidth(constraints.maxHeight) }
            val crowded = entry.value != null && width(ListingSlot.Name, name) + LISTING_GAP.roundToPx() +
                width(ListingSlot.Value) { ListingValue(entry) } > constraints.maxWidth
            onCrowded(crowded)
            val below = entry.value != null && (crowded || statusBelow)
            val body = subcompose(ListingSlot.Body) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LISTING_GAP)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        name()
                        ListingLine(entry, experimental, statusBelow = below)
                    }
                    if (!below) ListingValue(entry)
                }
            }.map { it.measure(constraints.copy(minWidth = constraints.maxWidth)) }
            layout(constraints.maxWidth, body.maxOfOrNull { it.height } ?: 0) { body.forEach { it.place(0, 0) } }
        }
        OpensChevron(focused, nameStyle, scale)
    }
}

private enum class ListingSlot { Name, Value, Body }

/** Narrower than this, as the bottom screen is, card statuses start under the names. */
private const val NARROW_CARD_SCREEN_DP = 800

private val LISTING_GAP = 16.dp

/**
 * The line under a card's name: what it is and its badges, then, when [statusBelow], its status.
 * The line is short and comes first. A status too long for what is left is the part cut short.
 */
@Composable
private fun ListingLine(entry: PluginListing, experimental: Boolean, statusBelow: Boolean) {
    val theme = LocalFoldTheme.current.theme
    val hint = style(theme.muted, theme.style.type.hint, theme)
    val status = entry.value.takeIf { statusBelow }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (experimental) AttentionBadge(RecompCopy.experimental)
        val line = entry.line
        val dot = @Composable { BasicText(" · ", style = hint, maxLines = 1) }
        // Each part after the first is set off by a dot, spaced as the one inside "32-bit only · Unavailable".
        val subtitle = @Composable {
            if (line != null) Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(line, modifier = Modifier.weight(1f, fill = false), style = hint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (entry.verified || status != null) dot()
            }
        }
        // The check its page's chip wears, in the same ink.
        val check = @Composable {
            if (entry.verified) Row(verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val badge = themeIcon("badge.check", R.drawable.ic_badge_check)
                    Image(badge.painter, contentDescription = null, colorFilter = badge.tint(theme.focus), modifier = Modifier.size(16.dp))
                    BasicText(app.foldcade.language.ApkPluginCopy.verified, style = hint, maxLines = 1)
                }
                if (status != null) dot()
            }
        }
        if (status == null) {
            Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) { subtitle() }
                check()
            }
        } else {
            // The status is measured first and keeps most of the room, then the check. The subtitle
            // gets what is left, and with too little left to say anything it is left out.
            Layout({ subtitle(); check(); ListingValue(entry, compact = true) }, Modifier.weight(1f, fill = false)) { measurables, constraints ->
                val height = constraints.maxHeight
                val subtitleSlot = measurables.getOrNull(0).takeIf { line != null }
                val checkSlot = measurables.getOrNull(if (line != null) 1 else 0).takeIf { entry.verified }
                val statusSlot = measurables.last()
                val room = constraints.maxWidth
                val subtitleWidth = subtitleSlot?.maxIntrinsicWidth(height) ?: 0
                val checkWidth = checkSlot?.maxIntrinsicWidth(height) ?: 0
                val statusWidth = statusSlot.maxIntrinsicWidth(height)
                val fits = subtitleWidth + checkWidth + statusWidth <= room
                val statusRoom = if (fits) statusWidth
                    else maxOf(room - subtitleWidth - checkWidth, (room * STATUS_SHARE).toInt()).coerceAtMost(statusWidth)
                val subtitleRoom = room - statusRoom - minOf(checkWidth, (room - statusRoom).coerceAtLeast(0))
                val showSubtitle = subtitleSlot != null && (fits || subtitleRoom >= MIN_LINE_ROOM.roundToPx())
                // Left out, the subtitle's room goes back to the status.
                val statusPlaced = statusSlot.measure(Constraints(
                    maxWidth = if (showSubtitle) statusRoom else minOf(statusWidth, (room - checkWidth).coerceAtLeast(statusRoom)),
                    maxHeight = height,
                ))
                val checkPlaced = checkSlot?.measure(Constraints(maxWidth = (room - statusPlaced.width).coerceAtLeast(0), maxHeight = height))
                val subtitlePlaced = subtitleSlot?.takeIf { showSubtitle }?.measure(Constraints(
                    maxWidth = (room - statusPlaced.width - (checkPlaced?.width ?: 0)).coerceAtLeast(0),
                    maxHeight = height,
                ))
                val parts = listOfNotNull(subtitlePlaced, checkPlaced, statusPlaced)
                val rowHeight = parts.maxOf { it.height }
                layout(parts.sumOf { it.width }, rowHeight) {
                    var x = 0
                    parts.forEach { it.place(x, (rowHeight - it.height) / 2); x += it.width }
                }
            }
        }
    }
}

/** Under this, a crowded card's subtitle would show little more than "…", so it is left out. */
private val MIN_LINE_ROOM = 72.dp

/** At least this much of a crowded line under a card's name is kept for its status. */
private const val STATUS_SHARE = 0.6f

@Composable
private fun AttentionBadge(label: String) {
    val theme = LocalFoldTheme.current.theme
    val ink = theme.style.colors.attention
    BasicText(
        label,
        Modifier.clip(theme.style.shape.control()).background(ink.copy(alpha = 0.16f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        style = style(ink, theme.style.type.hint, theme, bold = true),
        maxLines = 1,
    )
}

/**
 * What a plugin's or a port's card says needs doing, on its right: an update waiting in focus
 * ink on a pill, so it reads first; a fault in the attention colour; a release to install
 * with the cloud; all well with the check. [compact] is its size on the line under the name.
 */
@Composable
private fun ListingValue(entry: PluginListing, compact: Boolean = false, modifier: Modifier = Modifier) {
    val theme = LocalFoldTheme.current.theme
    val value = entry.value ?: return
    when {
        entry.fresh -> BasicText(
            value,
            modifier = modifier.clip(theme.style.shape.control()).background(theme.focus)
                .padding(horizontal = if (compact) 7.dp else 14.dp, vertical = if (compact) 2.dp else 6.dp),
            style = style(theme.background, theme.style.type.hint, theme, bold = true),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        else -> Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            // Under the name, beside the line's own Verified check, a second check would only repeat it.
            if (entry.healthy && !compact) {
                val check = themeIcon("badge.check", R.drawable.ic_badge_check)
                Image(check.painter, contentDescription = null, colorFilter = check.tint(theme.focus), modifier = Modifier.size(22.dp))
            }
            // A release to install wears the cloud its page's Install row does, so it reads as an action.
            if (entry.offer) {
                val cloud = themeIcon(R.drawable.symbol_cloud)
                Image(cloud.painter, contentDescription = null, colorFilter = cloud.tint(theme.onBackground), modifier = Modifier.size(if (compact) 18.dp else 24.dp))
            }
            BasicText(value, modifier = if (compact) Modifier.weight(1f, fill = false) else Modifier, style = style(when {
                entry.attention -> theme.style.colors.attention
                entry.offer -> theme.onBackground
                else -> theme.muted
            }, if (compact) theme.style.type.hint else theme.style.type.menuRow, theme), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A plugin's facts under its rows, side by side over a hairline: each a small label over its
 * value. They are read, never changed, so the D-pad passes them by; the last row keeps them in view.
 */
@Composable
private fun PluginFacts(facts: List<PageFact>, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    Column(modifier.fillMaxWidth().padding(top = 10.dp, start = 14.dp, end = 14.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(theme.onBackground.copy(alpha = theme.style.settings.borderAlpha)))
        // Side by side while they fit; on a narrower card, as the bottom screen's, a fact that
        // would break moves to the next line whole, so no value is cut mid-word.
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            facts.forEachIndexed { index, fact ->
                Column(Modifier.padding(end = if (index < facts.lastIndex) FACT_GAP else 0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(
                        fact.label.uppercase(),
                        style = style(theme.muted, theme.style.type.hint * FACT_LABEL, theme, bold = true).copy(letterSpacing = FACT_TRACKING),
                        maxLines = 1,
                    )
                    // Who signed it reads as Verified beside the title; here it is the fingerprint, for the curious.
                    BasicText(fact.value, style = style(theme.onBackground.copy(alpha = FACT_VALUE_ALPHA), theme.style.type.hint, theme),
                        maxLines = if (fact.wrap) 2 else 1, softWrap = fact.wrap, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** At least this between two facts on one line. */
private val FACT_GAP = 20.dp

/** A fact's label is smaller than its value, and tracked out, as a spec sheet's are. */
private const val FACT_LABEL = 0.78f
private val FACT_TRACKING = androidx.compose.ui.unit.TextUnit(0.08f, androidx.compose.ui.unit.TextUnitType.Em)
private const val FACT_VALUE_ALPHA = 0.82f

/**
 * One of a shelf's tiles: its art on a soft square, its name under it, and a badge when it
 * has one. The card's highlight lands on the square; the name brightens with it.
 */
@Composable
private fun ShelfTile(
    row: Row,
    model: PickerModel,
    focused: Boolean,
    scale: Float,
    modifier: Modifier,
) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val lit = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    val lift = bouncy(if (focused) 1f else 0f, scale)
    val label = rowText(row, model).label
    val inner = (row as? Row.SettingsTile)?.page
    val off = inner is SettingsInner.Host && model.streamHosts.none { it.key == inner.key && it.paired }
    val dim = if (off) design.settings.tileOffAlpha else 1f
    val corner = RoundedCornerShape(design.shape.highlightCornerDp.dp)
    Column(
        modifier.semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TILE_LABEL_GAP),
    ) {
        Box(Modifier.size(TILE_ART), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(corner)
                    .background(theme.onBackground.copy(alpha = design.menu.quickTileAlpha)),
            )
            Box(
                Modifier.fillMaxSize().lifted(lit, lift, grow = design.settings.artGrow, rest = design.settings.artRestAlpha),
                contentAlignment = Alignment.Center,
            ) {
                // RomM's tile is its connection, which wears the cloud as its row did.
                TileArt(inner?.let { innerArt(it, model) } ?: ShelfArt.Mark("cloud"), lit = 1f, off = off)
            }
            settingsTileStatus(row, model)?.let { status -> TileBadge(status, Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp)) }
        }
        BasicText(
            label,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).graphicsLayer {
                alpha = dim * design.settings.labelRestAlpha.let { it + (1f - it) * lit.value }
            },
            style = style(theme.onBackground, design.type.hint, theme, bold = true).copy(textAlign = TextAlign.Center),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A category's tiles as one strip, as the grid is ([SettingsShelf]): columns of one or two
 * tiles, four on screen. The strip glides a column at a time to follow the focus and runs
 * out to the card's own edge, fading there while more is beyond it. A tile that changes
 * place, as one whose saves start syncing leaves the front, travels to its new one.
 *
 * The card's one highlight lands where the focused tile's square rests once the strip
 * has, so the highlight and the strip arrive together rather than the highlight chasing.
 */
@Composable
private fun ShelfStrip(
    tiles: List<Row>,
    model: PickerModel,
    focus: Int?,
    first: Int,
    slots: SelectionSlots,
    interactive: Boolean,
    scale: Float,
    onTap: (Int) -> Unit,
    onScroll: (Int) -> Unit,
    modifier: Modifier,
) {
    val motion = LocalFoldTheme.current.theme.motion
    val density = LocalDensity.current
    val count = tiles.size
    val lines = SettingsShelf.lines(count)
    val last = SettingsShelf.lastFirst(count)
    val scrolls = SettingsShelf.scrolls(count)
    val reach = ringReach()
    val reachPx = with(density) { reach.toPx() }
    val roomPx = with(density) { BADGE_ROOM.toPx() }
    val gapPx = with(density) { SHELF_LINE_GAP.toPx() }
    val artPx = with(density) { TILE_ART.toPx() }
    val fadePx = with(density) { (reach + SHELF_FADE).toPx() }
    val anim = remember { Animatable(first.toFloat()) }
    val shift by glideState(first.toFloat(), motion.durationTravel, scale, anim = anim)
    // The strip's place in the card's column, which the highlight draws in.
    var frame by remember { mutableStateOf<Rect?>(null) }
    // Each tile's column and line, gliding when the tiles reorder, read only while placing.
    val places = tiles.mapIndexed { index, row ->
        key(row) {
            eased(SettingsShelf.column(index, count).toFloat(), motion.durationTravel, scale) to
                eased(SettingsShelf.line(index, count).toFloat(), motion.durationTravel, scale)
        }
    }
    frame?.let { strip ->
        val column = strip.width / SettingsShelf.shown
        val tile = (strip.height - roomPx - gapPx * (lines - 1)) / lines
        SideEffect {
            for (index in 0 until count) {
                val at = SettingsShelf.column(index, count)
                if (at !in first until first + SettingsShelf.shown) {
                    slots.rows.remove(index)
                    continue
                }
                val rect = Rect(
                    Offset(strip.left + (at - first) * column + (column - artPx) / 2f, strip.top + roomPx + SettingsShelf.line(index, count) * (tile + gapPx)),
                    Size(artPx, artPx),
                )
                if (slots.round[index] == true) slots.round[index] = false
                if (slots.rows[index] != rect) slots.rows[index] = rect
            }
        }
    }
    val swipes = rememberCoroutineScope()
    val drag = rememberDraggableState { delta ->
        val column = (frame?.width ?: 0f) / SettingsShelf.shown
        if (column > 0f) swipes.launch { anim.snapTo((anim.value - delta / column).coerceIn(-SHELF_GIVE, last + SHELF_GIVE)) }
    }
    Box(
        modifier
            .fillMaxWidth()
            .keepInView(focus != null)
            .onGloballyPositioned { coordinates ->
                val column = coordinates.parentLayoutCoordinates ?: return@onGloballyPositioned
                val rect = column.localBoundingBoxOf(coordinates, clipBounds = false)
                if (frame != rect) frame = rect
            }
            // Out over the card's margin on each side, so tiles slide off at the card's edge.
            .layout { measurable, constraints ->
                val wide = constraints.maxWidth + reachPx.roundToInt() * 2
                val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-reachPx.roundToInt(), 0) }
            }
            .then(if (scrolls) Modifier.shelfFade({ shift }, last, fadePx) else Modifier)
            .clipToBounds()
            .draggable(
                state = drag,
                orientation = Orientation.Horizontal,
                enabled = interactive && scrolls,
                onDragStopped = { velocity ->
                    val column = (frame?.width ?: 0f) / SettingsShelf.shown
                    if (column <= 0f) return@draggable
                    val target = (anim.value - velocity / column * SHELF_FLICK_SECONDS).roundToInt().coerceIn(0, last)
                    onScroll(target)
                    anim.animateTo(target.toFloat(), motion.glide(motion.durationTravel, scale, target - anim.value, anim.velocity))
                },
            ),
    ) {
        Layout(
            content = {
                tiles.forEachIndexed { index, row ->
                    key(row) {
                        ShelfTile(
                            row = row,
                            model = model,
                            focused = focus == index,
                            scale = scale,
                            modifier = if (interactive) Modifier.press { onTap(index) } else Modifier,
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val column = (constraints.maxWidth - reachPx * 2) / SettingsShelf.shown
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(column.roundToInt().coerceAtLeast(0))) }
            val tile = placeables.maxOfOrNull { it.height } ?: 0
            val height = (roomPx + tile * lines + gapPx * (lines - 1)).roundToInt()
            layout(constraints.maxWidth, height) {
                placeables.forEachIndexed { index, placeable ->
                    val (at, line) = places.getOrNull(index) ?: return@forEachIndexed
                    placeable.place(
                        (reachPx + (at.value - shift) * column).roundToInt(),
                        (roomPx + line.value * (tile + gapPx)).roundToInt(),
                    )
                }
            }
        }
    }
}

/** Fades the strip's edge while a column is beyond it, in as the strip leaves its end. */
private fun Modifier.shelfFade(shift: () -> Float, last: Int, band: Float): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (size.width <= 0f) return@drawWithContent
        val edge = (band / size.width).coerceAtMost(0.5f)
        // A mask: only its alpha counts.
        val solid = androidx.compose.ui.graphics.Color.Black
        val clear = androidx.compose.ui.graphics.Color.Transparent
        val before = shift().coerceIn(0f, 1f)
        val after = (last - shift()).coerceIn(0f, 1f)
        drawRect(
            Brush.horizontalGradient(
                0f to lerp(solid, clear, before),
                edge to solid,
                1f - edge to solid,
                1f to lerp(solid, clear, after),
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** Under a strip with tiles off screen: where the screen sits along it, as the grid's bar does. */
@Composable
private fun ShelfBar(count: Int, first: Int, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val start by glideState(first.toFloat(), theme.motion.durationTravel, scale)
    val columns = SettingsShelf.columns(count).toFloat()
    val density = LocalDensity.current
    val track = with(density) { SHELF_BAR_PX.toDp() }
    val thumb = track * (SettingsShelf.shown / columns)
    Box(Modifier.fillMaxWidth().padding(bottom = TILE_BLOCK_GAP), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .width(track)
                .height(with(density) { theme.style.tile.stripPx.toDp() })
                .background(theme.muted.copy(alpha = theme.style.tile.stripAlpha), theme.style.shape.control()),
        ) {
            Box(
                Modifier
                    .graphicsLayer { translationX = (track * (start / columns)).toPx() }
                    .width(thumb)
                    .fillMaxHeight()
                    .background(theme.onBackground, theme.style.shape.control()),
            )
        }
    }
}

/** The check while everything is fine, or the not-syncing cloud in the attention colour, on a dark disc. */
@Composable
private fun TileBadge(status: TileStatus, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val (icon, tint) = when (status) {
        TileStatus.Fine -> R.drawable.ic_badge_check to theme.focus
        TileStatus.Attention -> R.drawable.ic_badge_unsynced to theme.style.colors.attention
    }
    val badge = themeIcon(icon)
    Box(
        modifier
            .size(BADGE_SIZE)
            .clip(theme.style.shape.control())
            .background(theme.background.copy(alpha = theme.style.tile.statusBackingAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Image(painter = badge.painter, contentDescription = null, colorFilter = badge.tint(tint), modifier = Modifier.size(BADGE_SIZE - 6.dp))
    }
}

/** What a tile or a page's head wears. */
private sealed interface ShelfArt {
    /** A place's lit object, by its `mark.` slot. */
    data class Mark(val mark: String) : ShelfArt
    data class Monogram(val title: String) : ShelfArt

    /** An installed app's object, or its launcher icon when no pack draws one. */
    data class App(val packageName: String?) : ShelfArt
    data class Plugin(val packageName: String, val activity: String?) : ShelfArt

    /** A one-ink control glyph, by its slot. */
    data class Control(val slot: String) : ShelfArt
}

private fun innerArt(inner: SettingsInner, model: PickerModel): ShelfArt = when (inner) {
    SettingsInner.Romm -> ShelfArt.Mark("cloud")
    is SettingsInner.Emulator -> ShelfArt.App(emulatorShelf(model).firstOrNull { it.key == inner.key }?.packageName)
    is SettingsInner.Folder -> ShelfArt.Mark("folder")
    is SettingsInner.PluginCatalog -> ShelfArt.Mark(PluginRegistry.source(inner.packageName)?.mark ?: "cloud")
    // Installed ports use their app icon. Catalog entries use initials from their display title.
    is SettingsInner.Recomp -> if (model.recompRelease(inner.packageName).recompInstalled) ShelfArt.App(inner.packageName)
        else ShelfArt.Monogram(model.recomp(inner.packageName)?.shortTitle.orEmpty())
    // An emulator on this device wears its own icon, as its shelf tile above does; one to get wears the emulators mark.
    is SettingsInner.EmulatorApp -> if (model.emulatorInstalled(inner.packageName)) ShelfArt.App(inner.packageName) else ShelfArt.Mark("emulators")
    // A registry plugin, and its debug build, keep the mark its catalog card wore before it was installed.
    is SettingsInner.ApkPlugin -> PluginRegistry.sourceOrDebug(inner.packageName)?.let { ShelfArt.Mark(it.mark) }
        ?: ShelfArt.Plugin(inner.packageName, model.apkPlugins.firstOrNull { it.packageName == inner.packageName }?.activity)
    is SettingsInner.Host -> ShelfArt.Mark("moonlight")
    is SettingsInner.Backend -> ShelfArt.Mark("cloud")
    SettingsInner.Systems -> ShelfArt.Mark("emulators")
    SettingsInner.Add -> ShelfArt.Control("control.add")
}

/** [off] dims it, as a computer Foldcade is not paired with. [lit] is for art that fades in with focus. */
@Composable
private fun TileArt(art: ShelfArt, lit: Float, off: Boolean) {
    val theme = LocalFoldTheme.current.theme
    val alpha = lit * if (off) theme.style.settings.tileOffAlpha else 1f
    when (art) {
        is ShelfArt.Plugin -> {
            val context = androidx.compose.ui.platform.LocalContext.current
            val icon = androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, art) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { context.packageManager.getActivityIcon(android.content.ComponentName(art.packageName, art.activity ?: ""))
                        .let { it.toBitmap(128, 128) } }.getOrNull()
                }
            }.value
            if (icon != null) Image(icon.asImageBitmap(), null, Modifier.fillMaxSize(ART_FILL).graphicsLayer { this.alpha = alpha })
            else {
                val art = themeIcon(R.drawable.ic_status_plugins)
                Image(art.painter, null, Modifier.fillMaxSize(ART_FILL * SYMBOL_FILL).graphicsLayer { this.alpha = alpha }, colorFilter = art.tint(theme.onBackground))
            }
        }
        is ShelfArt.Mark -> MarkIcon(markGlyph(art.mark) ?: return, ART_FILL) { alpha }
        is ShelfArt.Monogram -> Box(
            Modifier.fillMaxSize(ART_FILL)
                .clip(theme.style.shape.control())
                .background(theme.onBackground.copy(alpha = theme.style.menu.quickTileAlpha * alpha)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(recompMonogram(art.title), style = style(theme.onBackground.copy(alpha = alpha), theme.style.type.menuRow, theme, bold = true), maxLines = 1)
        }
        is ShelfArt.App -> {
            val themed = appGlyph(art.packageName)
            if (themed != null) {
                MarkIcon(themed, ART_FILL) { alpha }
                return
            }
            // An app no pack draws keeps its own launcher icon, as its grid tile does.
            val icon = launcherIcon(art.packageName)
            if (icon != null) {
                LauncherImage(icon, contentDescription = null, modifier = Modifier.fillMaxSize(ART_FILL).graphicsLayer { this.alpha = alpha })
            } else {
                SymbolIcon("emulators", ART_FILL * SYMBOL_FILL, theme.onBackground) { alpha }
            }
        }
        is ShelfArt.Control -> {
            val icon = themeIconOrNull(art.slot, 128) ?: return
            Image(
                painter = icon.painter,
                contentDescription = null,
                colorFilter = icon.tint(theme.onBackground),
                modifier = Modifier.fillMaxSize(ART_FILL * SYMBOL_FILL).graphicsLayer { this.alpha = alpha },
            )
        }
    }
}

/**
 * Categories and rows normally share one height and one gap. System contracts padding
 * with menuFit when its pending permissions need more room. Six categories take 6 × 52 + 5 × 4 = 332dp, inside the
 * Thor's 468dp top screen less the page's margins, header, and the ring's reach. The card
 * beside them has the page's full height, about 410dp inside the ring's reach.
 */
private val ROW_HEIGHT = 52.dp
private val ROW_GAP = 4.dp

/**
 * A shelf's tiles. Two lines of them over three rows, with the strip's bar when it
 * scrolls, fit the card on the Thor's top screen without the card scrolling.
 */
private val TILE_ART = 56.dp
private val TILE_LABEL_GAP = 2.dp
private val TILE_LINE_GAP = 6.dp
private val TILE_BLOCK_GAP = 6.dp
private val BADGE_SIZE = 22.dp

/** Between the strip's two lines: a line's gap and a row's, as when each line was a row of the card. */
private val SHELF_LINE_GAP = TILE_LINE_GAP + ROW_GAP

/** Above the strip's first line, for the badge that sits over a tile's corner. */
private val BADGE_ROOM = 8.dp

/** How far past the ring's reach the strip's edge fades. */
private val SHELF_FADE = 8.dp

/** The strip's bar: as long as the grid's, in pixels as the grid's is. */
private const val SHELF_BAR_PX = 160f

/** How far a flick carries the strip: its speed as the finger lifts, for this long. */
private const val SHELF_FLICK_SECONDS = 0.15f

/** How far past either end a finger can pull the strip, in columns. */
private const val SHELF_GIVE = 0.3f
private val HEADER_ART = 64.dp

/** A page's head starts where the rows' art does. */
private val HEADER_INSET = 14.dp

/** A plugin's card on Settings › Plugins: taller than a row, for its name over its version. */
private val ENTRY_HEIGHT = 76.dp
private val ENTRY_ART = 52.dp

/** Beyond the ring's reach inside the card's scroll. */
private val CARD_EXTRA = 0.dp

/** How much of its square a tile's object fills, and a flat glyph within that. */
private const val ART_FILL = 0.84f
private const val SYMBOL_FILL = 0.62f

/** The art beside each category, from the theme's own set. */
private fun categoryIcon(category: SettingsCategory): Int = when (category) {
    SettingsCategory.Personalization -> R.drawable.ic_status_display
    SettingsCategory.Sound -> R.drawable.ic_status_volume_3
    SettingsCategory.Library -> R.drawable.symbol_library
    SettingsCategory.Players -> R.drawable.symbol_emulators
    // Ports of console games, apart from the emulators that play them.
    SettingsCategory.Recomps -> R.drawable.symbol_console
    SettingsCategory.Screens -> R.drawable.ic_status_settings
    // Named for the device, so it wears the device: the open clamshell.
    SettingsCategory.Device -> R.drawable.symbol_clamshell
    SettingsCategory.Plugins -> R.drawable.ic_status_plugins
    SettingsCategory.About -> R.drawable.ic_status_info
}

/** A port's release row: replacing a copy signed with another key wears the shield, as a permission does. */
private fun recompReleaseIcon(catalog: app.foldcade.language.PluginCatalogSetting): Int = when {
    catalog.differentKey || catalog.downloadBlocked && !catalog.busy -> R.drawable.symbol_shield
    catalog.showReleaseHold -> R.drawable.symbol_hourglass
    catalog.recompCanInstall && catalog.status != app.foldcade.language.PluginCatalogStatus.Unchecked -> R.drawable.symbol_cloud
    else -> releaseIcon(catalog)
}

/** A plugin's release row says what A does with its art: take the release, check again, or ask Android. */
private fun releaseIcon(catalog: app.foldcade.language.PluginCatalogSetting): Int = when (catalog.status) {
    app.foldcade.language.PluginCatalogStatus.NeedsPermission -> R.drawable.symbol_shield
    app.foldcade.language.PluginCatalogStatus.Ready, app.foldcade.language.PluginCatalogStatus.UpdateAvailable,
    app.foldcade.language.PluginCatalogStatus.Downloading, app.foldcade.language.PluginCatalogStatus.Installing,
    app.foldcade.language.PluginCatalogStatus.Failed -> R.drawable.symbol_cloud
    else -> if (catalog.canInstall) R.drawable.symbol_cloud else R.drawable.symbol_restart
}

/**
 * A settings row's art. Every row on every page leads with some, so each card reads as one
 * list rather than art here and gaps there. The menus keep [rowIcon] alone.
 */
private fun settingsRowIcon(row: Row): Int? = when (row) {
    // On a page that already shows the connection or the folder, the row wears the act.
    is Row.SignOut, is Row.ForgetFolder -> R.drawable.symbol_remove
    is Row.EditRomm -> R.drawable.symbol_rename
    is Row.PickFolderAgain -> R.drawable.symbol_folder
    // Under the Emulators shelf, so the rows share Systems' icon column.
    Row.SaveSetup -> R.drawable.symbol_saves
    Row.FindSaves, Row.FindGames -> R.drawable.ic_control_search
    Row.SyncLibrary -> R.drawable.ic_badge_sync
    Row.AddFolder -> R.drawable.symbol_folder
    Row.AddRomm -> R.drawable.symbol_cloud
    Row.Artwork -> R.drawable.symbol_art
    // SteamGridDB is where art comes from: the row wears the picture its page does (review-A 08).
    Row.ArtKey -> R.drawable.symbol_art
    Row.Cheevos, is Row.CheevosEmulator -> R.drawable.symbol_star
    is Row.StreamHost -> R.drawable.symbol_pc
    // A plugin's page: its release, the computers it may use, and the games it opens.
    is Row.PluginInstall -> R.drawable.symbol_restart
    // A port's page: its release, its saves, and its own update switch.
    is Row.RecompRelease -> R.drawable.symbol_restart
    is Row.RecompSetup -> R.drawable.symbol_console
    is Row.RecompSaves -> R.drawable.symbol_saves
    is Row.PlayerSave -> if (row.playerId == PEANUTS_PLAYER) R.drawable.symbol_saves else rowIcon(row)
    is Row.SaveCheck -> if (row.playerId == PEANUTS_PLAYER) R.drawable.symbol_shield else rowIcon(row)
    is Row.RecompAutoUpdate -> R.drawable.symbol_restart
    // A catalog emulator's page: its release, or the store a linked one comes from, and its update switch.
    is Row.EmulatorRelease -> R.drawable.symbol_cloud
    is Row.EmulatorAutoUpdate -> R.drawable.symbol_restart
    // Update checks share the update rows' icon; usage statistics are a privacy answer.
    is Row.SaveSetting -> when (row.launchFix) {
        null -> rowIcon(row)
        app.foldcade.language.SettingFix.Analytics -> R.drawable.symbol_shield
        // The driver is what Switch 2 games run on.
        app.foldcade.language.SettingFix.HokkaidoDriver -> R.drawable.symbol_nintendo_switch_2
        else -> R.drawable.symbol_restart
    }
    is Row.EmulatorAlternative -> R.drawable.symbol_emulators
    is Row.PluginGrant -> if (row.scope == app.foldcade.language.DEVICE_SCOPE) R.drawable.symbol_clamshell else R.drawable.symbol_pc
    // Root is a permission the plugin holds, as Android's are.
    is Row.DeviceRoot -> R.drawable.symbol_shield
    // Thor: the fan, and the lights round the sticks.
    Row.Fan -> R.drawable.ic_status_fan
    Row.StickLights -> R.drawable.ic_status_stick_lights
    is Row.PluginRouting -> R.drawable.symbol_moonlight
    // Look: the pack is a gem, its icons a framed mark, the scene's glow, how fast things move, the buttons.
    Row.Theme -> R.drawable.symbol_gem
    Row.IconTheme -> R.drawable.symbol_icon
    Row.Background -> R.drawable.symbol_flame
    Row.MotionSpeed -> R.drawable.symbol_rocket
    Row.ButtonLabels -> R.drawable.symbol_console
    Row.Music -> R.drawable.symbol_music
    Row.MusicTrack -> R.drawable.symbol_disc
    Row.MusicVolume -> R.drawable.ic_status_volume_3
    // System: the two screens, where games open, Home, Android's permissions, Storage, Backup.
    Row.ScreenLayout -> R.drawable.symbol_clamshell
    Row.PlayOn -> R.drawable.symbol_play_badge
    Row.SetAsHome, Row.DefaultHomeApp -> R.drawable.symbol_home
    Row.UsageAccess -> R.drawable.ic_status_playtime
    Row.NoticeAccess -> R.drawable.ic_status_bell
    // Storage is where space is tidied: the same symbol its own empty Foldcade tab wears.
    Row.Storage -> R.drawable.symbol_tidy
    Row.Backup -> R.drawable.symbol_saves
    Row.AndroidSettings -> R.drawable.symbol_android_apps
    Row.Version -> R.drawable.ic_status_info
    // What changed in the version installed: a star, as new things wear one. Copy version info keeps the i.
    is Row.WhatsNew -> R.drawable.symbol_star
    Row.AutomaticUpdates, Row.IncludePrereleases -> R.drawable.symbol_restart
    Row.Licenses -> R.drawable.symbol_shield
    else -> rowIcon(row)
}

@Composable
private fun Header(theme: Theme, back: PromptKey, titled: Boolean = true, onBack: () -> Unit) =
    PageHeader(theme, back, SettingsCopy.title.takeIf { titled }, onBack)

/**
 * A Settings page's head: Back's key and the page's [title] on one pill, which a tap also
 * closes. Settings, Themes and Licenses wear it. Without a title it is the key alone.
 */
@Composable
internal fun PageHeader(theme: Theme, back: PromptKey, title: String?, onBack: () -> Unit) {
    Row(
        Modifier
            .clip(theme.style.shape.control())
            .background(theme.surface)
            .press(onBack)
            .padding(start = 12.dp, end = if (title != null) 24.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PromptImage(promptGlyph(back), 32.dp)
        if (title != null) BasicText(title, style = style(theme.onBackground, theme.style.type.heroTitle, theme, bold = true, display = true))
    }
}

/** A Settings page's card: the lifted fill and the faint border, as tall as the page. */
internal fun Modifier.settingsCard(theme: Theme): Modifier {
    val design = theme.style
    val card = RoundedCornerShape(design.metrics.cardCornerDp.dp)
    return clip(card)
        .background(cardFill(theme, design.settings.cardLift))
        .border(design.settings.borderDp.dp, theme.onBackground.copy(alpha = design.settings.borderAlpha), card)
}

/** The margins round a Settings page on the top screen. */
internal val SETTINGS_PAGE_H = 40.dp
internal val SETTINGS_PAGE_V = 16.dp

/** A category: its art and one word, always the same height so the highlight never changes size. */
@Composable
private fun CategoryRow(
    title: String,
    icon: Int,
    labelled: Boolean,
    selected: Boolean,
    focused: Boolean,
    scale: Float,
    height: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val theme = LocalFoldTheme.current.theme
    val chosen = eased(if (selected) 1f else 0f, theme.motion.durationFocus, scale)
    val lift = bouncy(if (focused) 1f else 0f, scale)
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .keepInView(focused)
            .press(onClick)
            // Art alone still says which category it is.
            .then(if (labelled) Modifier else Modifier.semantics { contentDescription = title })
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val art = themeIcon(icon)
        Image(
            painter = art.painter,
            contentDescription = null,
            colorFilter = art.tint(theme.onBackground),
            modifier = Modifier.size(34.dp).lifted(chosen, lift, grow = theme.style.settings.artGrow, rest = theme.style.settings.artRestAlpha),
        )
        if (labelled) BasicText(
            title,
            modifier = Modifier.graphicsLayer {
                alpha = theme.style.settings.labelRestAlpha.let { it + (1f - it) * chosen.value }
                translationX = chosen.value * 4.dp.toPx()
            },
            style = style(theme.onBackground, theme.style.type.menuRow, theme, bold = true),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A held row's press: A is held while the finger is down, and letting go early leaves the row as it was. */
private fun Modifier.holdPress(app: FoldcadeApp, index: Int, screen: HostScreen, onEffect: (Effect?) -> Unit): Modifier = pointerInput(index) {
    detectTapGestures(onPress = {
        val key = promptKeyOf(app.shell.model.faceMap.confirmKey) ?: PromptKey.FaceA
        app.shell.setPromptHeld(key, true, app.shell.inputWindow(screen))
        app.shell.touchSettingsRow(index, screen)
        // A release after the hold is done, before the next tick, completes it here: its effect must run.
        try { tryAwaitRelease() } finally { onEffect(app.shell.setPromptHeld(key, false, app.shell.inputWindow(screen))) }
    })
}

/**
 * A plugin's release row fills as its download does, in the hold's ink, and stays full while
 * Android installs it. The fill drains once the row has its answer.
 */
@Composable
private fun downloadFill(model: PickerModel, row: Row, scale: Float): Modifier {
    val catalog = when (row) {
        is Row.PluginInstall -> model.pluginCatalog(row.packageName)
        is Row.RecompRelease -> model.recompRelease(row.packageName)
        is Row.EmulatorRelease -> model.emulatorRelease(row.packageName).takeIf { model.emulatorApp(row.packageName)?.linked == false } ?: return Modifier
        else -> return Modifier
    }
    val theme = LocalFoldTheme.current.theme
    val target = when (catalog.status) {
        app.foldcade.language.PluginCatalogStatus.Downloading -> (catalog.progress ?: 0) / 100f
        app.foldcade.language.PluginCatalogStatus.Installing -> 1f
        else -> 0f
    }
    val shown = eased(target, theme.motion.durationFocus, scale)
    return Modifier.drawBehind {
        if (shown.value > 0f) drawRoundRect(
            theme.focus.copy(alpha = theme.style.menu.holdAlpha),
            size = Size(size.width * shown.value, size.height),
            cornerRadius = CornerRadius(theme.style.shape.highlightCornerDp.dp.toPx()),
        )
    }
}

/** The fill a held row grows while it is held, and the shake when it is let go early. */
@Composable
private fun holdFeedback(model: PickerModel, row: Row, scale: Float): Modifier {
    if (!row.destructive()) return Modifier
    val theme = LocalFoldTheme.current.theme
    val motion = theme.motion
    val shake = remember { Animatable(0f) }
    LaunchedEffect(model.deleteShake) {
        if (model.deleteShake == 0) return@LaunchedEffect
        shake.snapTo(-theme.style.motion.shakePx)
        shake.animateTo(theme.style.motion.shakePx, motion.playful(motion.durationShort, scale))
        shake.animateTo(0f, motion.playful(motion.durationShort, scale))
    }
    return Modifier.graphicsLayer { translationX = shake.value }.drawBehind {
        if (model.deleteHold?.row == row) drawRoundRect(
            theme.focus.copy(alpha = theme.style.menu.holdAlpha),
            size = Size(size.width * motion.holdFill(model.deleteProgress), size.height),
            cornerRadius = CornerRadius(theme.style.shape.highlightCornerDp.dp.toPx()),
        )
    }
}

@Composable
private fun Modifier.press(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return focusProperties { canFocus = false }
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

private fun style(color: Color, size: TextUnit, theme: Theme, bold: Boolean = false, display: Boolean = false): TextStyle = TextStyle(
    color = color,
    fontSize = size,
    fontFamily = if (display) theme.displayFont else theme.font,
    fontWeight = if (bold) theme.style.type.strongWeight else theme.style.type.bodyWeight,
)

/** Narrower than this, as the Thor's bottom screen, Settings drops its words beside the card. */
private val COMPACT_BELOW = 640.dp

/** The categories' column with art alone: the art and the row's padding on each side. */
private val COMPACT_COLUMN = 66.dp
