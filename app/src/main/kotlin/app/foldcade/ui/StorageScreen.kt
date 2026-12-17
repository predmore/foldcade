package app.foldcade.ui

import app.foldcade.language.storageFailureNote
import app.foldcade.language.StorageFailureNote
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.itemsIndexed
import app.foldcade.language.sdInUse
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import app.foldcade.FoldcadeApp
import app.foldcade.R
import app.foldcade.language.Effect
import app.foldcade.language.HostScreen
import app.foldcade.language.MARK_CLOUD
import app.foldcade.language.MARK_CONSOLE
import app.foldcade.language.Meaning
import app.foldcade.language.PromptKey
import app.foldcade.language.StorageArt
import app.foldcade.language.StorageBasket
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageLookCopy
import app.foldcade.language.StorageMark
import app.foldcade.language.StoragePage
import app.foldcade.language.StorageRowMark
import app.foldcade.language.StorageSegmentKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageStrip
import app.foldcade.language.StorageTab
import app.foldcade.language.StorageVolume
import app.foldcade.language.Theme
import app.foldcade.language.actionFaces
import app.foldcade.language.attention
import app.foldcade.language.exception
import app.foldcade.language.mark
import app.foldcade.language.promptKeyOf
import app.foldcade.language.rowMark
import app.foldcade.language.storageBasket
import app.foldcade.language.storageFacts
import app.foldcade.language.storageHints
import app.foldcade.language.storageLegend
import app.foldcade.language.storageSegmentTint
import app.foldcade.language.storageSegments
import app.foldcade.language.storageUnknownKinds
import app.foldcade.language.usedBytes
import app.foldcade.language.nearlyEmpty
import app.foldcade.language.appsHidden
import app.foldcade.language.StorageMessageKind
import app.foldcade.language.storageMessageKind
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The top screen explains the list: the focused item large, with what deleting it costs; what is
 * checked, in one line that grows into the whole basket while X is held; and the device's capacity,
 * with the checked bytes lifted out of their segments and draining into free space as the hold fills.
 */
@Composable
internal fun StorageTop(app: FoldcadeApp, page: StoragePage, holding: Boolean, progress: Float, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    Box(Modifier.fillMaxSize().background(theme.background.copy(alpha = 1f))) {
        Column(Modifier.fillMaxSize().padding(horizontal = TOP_EDGE_H, vertical = TOP_EDGE_V)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // Without usage access the bottom shows only the ask, so the top doesn't describe an app the list hides.
                val item = page.focused.takeUnless { page.appsHidden }
                // Built once per page or hold change, not on each frame the hold's progress moves.
                val basket = remember(page, holding) { storageBasket(page, holding) }
                // Over the item, the basket rises while X is held; the item settles back under it.
                val full = presence(basket.takeIf { holding && it.items.isNotEmpty() }, theme.motion.durationFocus, scale)
                // The item and the basket never show together: the item settles away in the first half, the basket rises in
                // the second, and letting go early runs it back the same way, so neither is ever drawn over the other.
                Box(Modifier.fillMaxSize().sinking { (full.progress.value * 2f).coerceIn(0f, 1f) * BASKET_SINK }) {
                    SlideSwap(
                        target = StorageSubject(item, page.rows.indexOfFirst { it.id == item?.id }.coerceAtLeast(0), page.tab),
                        scale = scale,
                        distance = 28.dp,
                        vertical = true,
                        direction = { from, to -> if (from.tab != to.tab) to.tab.compareTo(from.tab) else to.order.compareTo(from.order) },
                        key = { it.item?.id ?: "overview:${it.tab}" },
                    ) { subject ->
                        val shown = subject.item
                        if (shown != null) ItemShowcase(app, shown, page.sdInUse, scale)
                        else Overview(page, scale)
                    }
                }
                full.shown?.let { shown ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        BasketCard(app, shown, if (holding) progress else 0f, Modifier.fillMaxWidth().rise { ((full.progress.value - 0.5f) * 2f).coerceIn(0f, 1f) })
                    }
                }
            }
            val line = remember(page, holding) { storageBasket(page).takeIf { it.items.isNotEmpty() && !holding } }
            val lineShown = presence(line, theme.motion.durationFocus, scale)
            Box(Modifier.collapsing { 1f - lineShown.progress.value }.graphicsLayer { alpha = lineShown.progress.value }) {
                lineShown.shown?.let { BasketLine(it, Modifier.padding(top = 14.dp)) }
            }
            // What a partial delete left behind, and the name to look for, with room for all of it, over the strip.
            val failure = presence(page.message?.let(::storageFailureNote), theme.motion.durationFocus, scale)
            Box(Modifier.collapsing { 1f - failure.progress.value }.graphicsLayer { alpha = failure.progress.value }) {
                failure.shown?.let { FailureNote(it, theme, design.type.heroMeta, Modifier.padding(top = 14.dp)) }
            }
            Spacer(Modifier.height(18.dp))
            // The overview already shows free space. Used space always heads the bar.
            val strips = remember(page, holding) { storageSegments(page, holding) }
            CapacityStrips(page, strips, holding, progress, compact = false, scale = scale, showFree = page.focused != null && !page.appsHidden)
        }
    }
}

/** What the top screen is showing, and where it sits in the list, so it slides the way focus went. */
private data class StorageSubject(val item: StorageItem?, val order: Int, val tab: StorageTab)

/**
 * The focused item: a card of what it is and what deleting it costs, and its art on the left no
 * taller than that card, both centred on one line, so the art never overhangs the card.
 */
@Composable
private fun ItemShowcase(app: FoldcadeApp, item: StorageItem, sdInUse: Boolean, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    androidx.compose.ui.layout.Layout(
        content = {
            Box(contentAlignment = Alignment.Center) { ItemArt(app, item, big = true, Modifier.fillMaxHeight()) }
            ItemFacts(item, sdInUse, theme, scale, Modifier)
        },
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
    ) { measurables, constraints ->
        val gap = TOP_GAP.roundToPx()
        val artMax = (constraints.maxWidth * ART_SHARE).toInt()
        val card = measurables[1].measure(constraints.copy(minWidth = constraints.maxWidth - artMax - gap, maxWidth = constraints.maxWidth - artMax - gap, minHeight = 0))
        val art = measurables[0].measure(androidx.compose.ui.unit.Constraints(maxWidth = artMax, minHeight = card.height, maxHeight = card.height))
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Top-aligned, as Saves' top is: the title stays put from item to item however many facts follow.
            val y = 0
            art.place((artMax - art.width) / 2, y)
            card.place(artMax + gap, y)
        }
    }
}

/**
 * The item, large: its name, its size as the big fact, then what it is, where it is, what it
 * includes and when it was played, each led by its symbol, and last the line about deleting it.
 */
@Composable
private fun ItemFacts(item: StorageItem, sdInUse: Boolean, theme: Theme, scale: Float, modifier: Modifier) {
    val design = theme.style
    Column(
        modifier
            .clip(RoundedCornerShape(design.metrics.cardCornerDp.dp))
            .background(theme.surface.copy(alpha = design.hero.cardAlpha))
            .padding(CARD_PAD),
        verticalArrangement = Arrangement.spacedBy(design.saves.gapDp.dp),
    ) {
        // The name, a step smaller when it is long so it rarely needs a second line, then the size as the big fact.
        val title = if (item.name.length > LONG_NAME) design.type.heroTitle * LONG_TITLE else design.type.heroTitle
        BasicText(item.name, style = storageStyle(theme.onBackground, title, theme, bold = true, display = true),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        SizeText(item, design.type.heroTitle * BIG_SIZE, display = true, scale = scale)
        val played = StorageCopy.lastPlayed(item.lastPlayedMillis, LocalDate.now(), ZoneId.systemDefault()).takeIf { item.playedKnown }
        // The facts take what room is left; the cost line under them always shows whole.
        FitColumn(Modifier.weight(1f, fill = false), gap = design.saves.gapDp.dp) {
            storageFacts(item, played, sdInUse).forEach { Fact(it.symbol, it.text, theme) }
        }
        item.costLine?.let { line ->
            Spacer(Modifier.height(2.dp))
            CostLine(item.mark, line, item.status?.attention == true, theme, design.type.heroMeta, lines = 3)
        }
    }
}

/** Its children top to bottom, as many as fit whole; the rest wait off the card rather than show cut. */
@Composable
private fun FitColumn(modifier: Modifier, gap: Dp, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, constraints ->
        val space = gap.roundToPx()
        val loose = constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
        val placed = ArrayList<androidx.compose.ui.layout.Placeable>()
        var used = 0
        for (measurable in measurables) {
            val placeable = measurable.measure(loose)
            val next = used + (if (placed.isEmpty()) 0 else space) + placeable.height
            if (next > constraints.maxHeight) break
            placed += placeable
            used = next
        }
        layout(constraints.maxWidth, used.coerceAtLeast(constraints.minHeight)) {
            var y = 0
            placed.forEach { it.place(0, y); y += it.height + space }
        }
    }
}

/** No rows yet, or none to focus: the free space, large, and what it is out of. */
@Composable
private fun Overview(page: StoragePage, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val internal = page.capacity[StorageVolume.Internal]
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TOP_GAP)) {
        Box(Modifier.fillMaxHeight(OVERVIEW_MARK).aspectRatio(1f), contentAlignment = Alignment.Center) {
            SymbolIcon(StorageLookCopy.tabSymbol(page.tab), 1f, theme.onBackground, alpha = { design.menu.artRestAlpha })
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (internal != null) {
                BasicText(StorageCopy.free(internal.freeBytes), style = storageStyle(if (internal.attention) design.colors.attention else theme.onBackground,
                    design.type.heroTitle * OVERVIEW_SIZE, theme, bold = true, display = true), maxLines = 1)
                BasicText(StorageCopy.overview(internal.totalBytes), style = storageStyle(theme.muted, design.type.heroMeta, theme), maxLines = 1)
            }
            if (page.appsHidden) BasicText(StorageLookCopy.usageAsk, style = storageStyle(theme.muted, design.type.heroMeta, theme))
            else if (page.measuring) Pulse(scale) { BasicText(StorageLookCopy.measuring(page.tab), style = storageStyle(theme.muted, design.type.heroMeta, theme)) }
        }
    }
}

/** What is checked, in one line over the strip: how many, how much, and how many are the only copy. */
@Composable
private fun BasketLine(basket: StorageBasket, modifier: Modifier = Modifier) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // The cost line's own tick, flat in the focus colour: one check mark on the card, not two kinds.
        Box(Modifier.size(FACT_ICON), contentAlignment = Alignment.Center) {
            val tick = themeIcon("badge.check", R.drawable.ic_badge_check)
            Image(tick.painter, contentDescription = null, colorFilter = tick.tint(theme.focus), modifier = Modifier.size(FACT_ICON))
        }
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = theme.onBackground)) { append(basket.title) }
                basket.onlyCopiesLabel?.let {
                    withStyle(SpanStyle(color = theme.muted)) { append(" · ") }
                    withStyle(SpanStyle(color = design.colors.attention)) { append(it) }
                }
            },
            style = storageStyle(theme.onBackground, design.type.heroMeta, theme, bold = true),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The whole basket while X is held: how many and how much, each item with its picture and its
 * size in one column, and the costs that apply, once each. A bar along the card's foot fills
 * with the hold, so the card reads as "exactly this goes" while it does.
 */
@Composable
private fun BasketCard(app: FoldcadeApp, basket: StorageBasket, progress: Float, modifier: Modifier, compact: Boolean = false) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val motion = theme.motion
    val corner = design.metrics.cardCornerDp.dp
    val ring = remember(theme) { FocusRing(theme) }
    // In the card on one screen there is less room: a little less padding and a smaller title.
    val pad = if (compact) COMPACT_PAD else CARD_PAD
    Column(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(theme.surface)
            .border(design.settings.borderDp.dp, theme.onBackground.copy(alpha = design.settings.borderAlpha), RoundedCornerShape(corner))
            .drawWithContent {
                drawContent()
                // The hold's progress, a bar along the foot, inside the card's own corners.
                val bar = BASKET_BAR.toPx()
                val top = size.height - bar
                drawRect(theme.onBackground.copy(alpha = design.menu.quickTileAlpha), topLeft = Offset(0f, top), size = Size(size.width, bar))
                val filled = size.width * motion.holdFill(progress)
                if (filled > 0f) drawRect(Brush.horizontalGradient(listOf(ring.start, ring.end), endX = size.width), topLeft = Offset(0f, top), size = Size(filled, bar))
            }
            .padding(start = pad, end = pad, top = pad - 4.dp, bottom = pad + BASKET_BAR),
        verticalArrangement = Arrangement.spacedBy(BASKET_GAP),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // The only copies are named in the list and said in the first cost line; the header needn't say it a third time.
            BasicText(basket.title, Modifier.weight(1f, fill = false), style = storageStyle(theme.onBackground, if (compact) design.type.heroTitle * COMPACT_TITLE else design.type.heroTitle, theme, bold = true, display = true),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasketBody(app, basket)
    }
}

/**
 * The names and the costs, fitted to the card's room. The costs always show whole, removal for
 * good first; the names give way to them, as many as fit with "and N more" for the rest.
 */
@Composable
private fun BasketBody(app: FoldcadeApp, basket: StorageBasket) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gap = BASKET_GAP.roundToPx()
        val loose = constraints.copy(minWidth = constraints.maxWidth, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
        val costs = subcompose("costs") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BASKET_GAP)) {
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(design.settings.borderDp.dp).background(theme.onBackground.copy(alpha = design.dialog.borderAlpha)))
                basket.costs.forEach { (cost, line) ->
                    val mark = when (cost) {
                        StorageCost.OnlyCopy -> StorageMark.Gone
                        StorageCost.AppInfo -> StorageMark.AppInfo
                        StorageCost.Leftovers, StorageCost.Restore -> StorageMark.Info
                        else -> StorageMark.Returns
                    }
                    CostLine(mark, line, attention = false, theme, design.type.dialogBody, lines = 3)
                }
            }
        }.map { it.measure(loose) }
        val costsHeight = costs.sumOf { it.height }
        // Whatever room is left holds names, at most five; when not all fit, the last place says how many more.
        val pitch = (BASKET_ROW + BASKET_GAP).roundToPx()
        val room = if (constraints.hasBoundedHeight) constraints.maxHeight - costsHeight else Int.MAX_VALUE
        val fits = ((room - BASKET_GAP.roundToPx()) / pitch).coerceIn(0, BASKET_NAMES)
        val all = basket.ordered
        // An item that goes for good is always named, even if that costs the card its last bit of room.
        val named = if (basket.onlyCopies > 0) 1 else 0
        val names = if (all.size <= fits) all.size else maxOf(fits - 1, named)
        val more = all.size - names
        // With room for no name at all, the title's count says it; a lone "and 5 more" would not.
        val listed = names > 0
        val list = subcompose("names") {
            Column(Modifier.fillMaxWidth().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(BASKET_GAP)) {
                all.take(names).forEach { item -> BasketRow(app, item) }
                if (more > 0) BasicText(StorageCopy.more(more), Modifier.height(BASKET_ROW).padding(start = BASKET_THUMB + 14.dp, top = 4.dp),
                    style = storageStyle(theme.muted, design.type.dialogBody, theme))
            }
        }.map { it.measure(loose) }
        val listHeight = if (listed) list.sumOf { it.height } + gap else 0
        val height = listHeight + costsHeight
        layout(constraints.maxWidth, height) {
            var y = 0
            if (listed) list.forEach { it.place(0, y); y += it.height }
            y = listHeight
            costs.forEach { it.place(0, y); y += it.height }
        }
    }
}

/** One item going: its picture, its name, "Only copy" when it is, and its size in the card's right column. */
@Composable
private fun BasketRow(app: FoldcadeApp, item: StorageItem) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    Row(Modifier.fillMaxWidth().height(BASKET_ROW), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.size(BASKET_THUMB).clip(RoundedCornerShape(design.shape.thumbCornerDp.dp / 3))
                .background(theme.onBackground.copy(alpha = design.menu.quickTileAlpha)),
            contentAlignment = Alignment.Center,
        ) { ItemArt(app, item, big = false, Modifier.fillMaxSize()) }
        BasicText(item.name, Modifier.weight(1f), style = storageStyle(theme.onBackground, design.type.heroMeta, theme),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.status == StorageStatus.OnlyCopy) {
            BasicText(StorageStatus.OnlyCopy.label, style = storageStyle(design.colors.attention, design.type.hint, theme), maxLines = 1)
        }
        BasicText(item.sizeLabel, style = storageStyle(theme.onBackground, design.type.heroMeta, theme, bold = true).copy(textAlign = TextAlign.End),
            modifier = Modifier.widthIn(min = BASKET_SIZE), maxLines = 1)
    }
}

/** An item's size: bold once known, a muted dash breathing while it is first measured, and nothing when it can't be known. */
@Composable
private fun SizeText(item: StorageItem, size: TextUnit, display: Boolean, scale: Float, modifier: Modifier = Modifier) {
    val theme = LocalFoldTheme.current.theme
    if (!item.sizeKnown && !item.measuring) return
    Measuring(item.measuring, scale) {
        BasicText(item.sizeLabel, modifier, style = storageStyle(if (item.sizeKnown) theme.onBackground else theme.muted, size, theme, bold = true, display = display),
            maxLines = 1, softWrap = false)
    }
}

/** The line about deleting, led by its symbol: the sync check for what comes back, the attention cloud for what does not, an hourglass for a lock that passes. */
@Composable
private fun CostLine(mark: StorageMark?, line: String, attention: Boolean, theme: Theme, size: TextUnit, lines: Int, icon: Dp = FACT_ICON) {
    val design = theme.style
    val (slot, fallback, tint) = when (mark) {
        StorageMark.Returns -> Triple("badge.check", R.drawable.ic_badge_check, theme.focus)
        StorageMark.Gone -> Triple("badge.unsynced", R.drawable.ic_badge_unsynced, design.colors.attention)
        // A save that isn't safe yet wears the Saves page's attention cloud. A lock that passes on its own, as an
        // emulator still open, is busy rather than protected: a quiet hourglass, never the shield that reads "safe".
        StorageMark.Locked -> if (attention) Triple("badge.unsynced", R.drawable.ic_badge_unsynced, design.colors.attention)
            else Triple("symbol.hourglass", R.drawable.symbol_hourglass, theme.muted)
        StorageMark.AppInfo, StorageMark.Info, null -> Triple("status.info", R.drawable.ic_status_info, theme.muted)
    }
    val ink = if (mark == StorageMark.Gone || (mark == StorageMark.Locked && attention)) design.colors.attention else theme.onBackground
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val glyph = themeIcon(slot, fallback)
        val iconSize = icon
        val lineHeight = with(LocalDensity.current) { size.toDp() } * 1.3f
        Box(Modifier.size(iconSize, lineHeight), contentAlignment = Alignment.Center) {
            Image(glyph.painter, contentDescription = null, colorFilter = glyph.tint(tint), modifier = Modifier.size(iconSize))
        }
        BasicText(line, style = storageStyle(ink, size, theme), maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * What a partial delete or restore left behind: the row's name on a line of its own, cut short if it must be, then
 * the reason whole, so where to go next is never what gets cut.
 */
@Composable
private fun FailureNote(note: StorageFailureNote, theme: Theme, size: TextUnit, modifier: Modifier) {
    val design = theme.style
    Row(modifier, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val lineHeight = with(LocalDensity.current) { size.toDp() } * 1.3f
        Box(Modifier.size(FACT_ICON, lineHeight), contentAlignment = Alignment.Center) {
            val cloud = themeIcon("badge.unsynced", R.drawable.ic_badge_unsynced)
            Image(cloud.painter, contentDescription = null, colorFilter = cloud.tint(design.colors.attention), modifier = Modifier.size(FACT_ICON))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            note.name?.let { BasicText(it, style = storageStyle(theme.onBackground, size, theme, bold = true), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            BasicText(note.reason, style = storageStyle(design.colors.attention, size, theme), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Fact(symbol: String, value: String, theme: Theme) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(FACT_ICON), contentAlignment = Alignment.Center) { SymbolIcon(symbol, 1f, theme.muted) }
        BasicText(value, style = storageStyle(theme.onBackground, theme.style.type.heroMeta, theme), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * An item's picture: a game's cover, an app's icon, or the symbol for one of Foldcade's own
 * folders. [big] is the top screen's, which keeps a cover's own shape; a row's is a square.
 */
@Composable
private fun ItemArt(app: FoldcadeApp, item: StorageItem, big: Boolean, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val corner = if (big) theme.style.metrics.cardCornerDp.dp / 2 else theme.style.shape.thumbCornerDp.dp / 2
    when (val art = item.art) {
        is StorageArt.Game -> {
            // Looked up again whenever Home's catalog merges: on a cold start the first look finds only a placeholder.
            val catalog = app.shell.homeCatalogEpoch
            val running = remember(art.id, catalog) { app.shell.runningApp(app.shell.homeTileOf(art.id)) }
            val cover = rememberArt(app, running.record, running.query)?.cover
            val picture = cover?.let { rememberCoverPainter(app, it, if (big) COVER_PX else THUMB_PX, square = !big) }
            Box(modifier, contentAlignment = Alignment.Center) {
                when {
                    picture != null && big -> Image(picture.painter, contentDescription = null,
                        modifier = Modifier.aspectRatio(picture.ratio, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(corner)),
                        contentScale = ContentScale.Crop)
                    picture != null -> Image(picture.painter, contentDescription = null,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(corner)), contentScale = ContentScale.Crop)
                    else -> Box(Modifier.fillMaxSize(if (big) OBJECT_FILL else 1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        // The game is here, on this device: a placeholder's "only on RomM" cloud would say otherwise.
                        MarkIcon(running.mark?.takeUnless { it == MARK_CLOUD } ?: MARK_CONSOLE, if (big) theme.style.hero.markScale else ROW_MARK)
                    }
                }
            }
        }
        is StorageArt.App -> {
            val glyph = appGlyph(art.packageName, if (big) 640 else 256)
            val icon = if (glyph == null) launcherIcon(art.packageName) else null
            Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
                val inner = Modifier.fillMaxSize(if (big) OBJECT_FILL else 1f)
                when {
                    glyph != null -> Box(inner, contentAlignment = Alignment.Center) { MarkIcon(glyph, 1f) }
                    icon != null -> Image(icon.image, contentDescription = null,
                        modifier = inner.clip(if (icon.fullBleed) RoundedCornerShape(corner) else RoundedCornerShape(0.dp)), contentScale = ContentScale.Fit)
                }
            }
        }
        is StorageArt.Mark -> Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
            // A game found before its art is known wears the console mark a game without a cover keeps, so the row
            // doesn't change kind of picture when the catalog names it; Foldcade's own folders wear their symbols.
            if (art.kind == StorageKind.RommGame || art.kind == StorageKind.LocalGame) {
                Box(Modifier.fillMaxSize(if (big) OBJECT_FILL else 1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                    MarkIcon(MARK_CONSOLE, if (big) theme.style.hero.markScale else ROW_MARK)
                }
            } else {
                SymbolIcon(StorageLookCopy.markSymbol(art.kind), if (big) BIG_SYMBOL else ROW_SYMBOL, theme.onBackground, alpha = { if (big) theme.style.menu.artRestAlpha else 1f })
            }
        }
    }
}

/**
 * The capacity of each volume. The bar is what is used, split by what uses it at true proportions,
 * so on a big, mostly empty disk it still answers "what is using my space"; how much is free, out
 * of how much, is said in words above it. An SD card gets the same treatment, slimmer and on one line.
 * After a hold completes, the drained bars stay as they were until the new sizes arrive, then
 * every segment eases to its new share.
 */
@Composable
private fun CapacityStrips(page: StoragePage, live: List<StorageStrip>, holding: Boolean, progress: Float, compact: Boolean, scale: Float, showFree: Boolean = true) {
    val theme = LocalFoldTheme.current.theme
    // A plain holder, read and written in the same pass, as presence() keeps its last value.
    val held = remember { arrayOfNulls<List<StorageStrip>>(1) }
    if (holding) held[0] = live
    else if (!page.deleting) held[0] = null
    val kept = held[0]
    val strips = if (!holding && page.deleting && kept != null) kept else live
    val drain = when {
        holding -> theme.motion.holdFill(progress)
        page.deleting && kept != null -> 1f
        else -> 0f
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp)) {
        strips.forEach { strip ->
            androidx.compose.runtime.key(strip.volume) {
                if (strip.volume == StorageVolume.Internal) InternalStrip(strip, drain, compact, unknown = storageUnknownKinds(page), showFree = showFree, scale = scale)
                // With one screen, an SD card with next to nothing on it isn't worth a line.
                else if (!compact || !strip.nearlyEmpty) CardStrip(strip, drain, scale)
            }
        }
    }
}

/**
 * Internal storage. Above the bar, what it shows is named where it starts, "90.8 GB used", and the
 * free space of the whole disk sits at the other end, so a full bar never reads as a full disk.
 * Under it, the legend, without kinds that hold nothing. With one screen the head says what is
 * free and "used" leads the legend. Kinds under 1% of the used space step out on both, and a legend still too wide wraps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InternalStrip(strip: StorageStrip, drain: Float, compact: Boolean, unknown: Set<StorageSegmentKind>, showFree: Boolean, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!compact) {
            // One line on the left, what the bar shows first: nothing sits over the bar's end, where it would read as the disk's.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val heading = if (showFree) usedAndFree(strip, theme) else AnnotatedString(StorageLookCopy.used(strip))
                BasicText(heading, style = storageStyle(theme.onBackground, design.type.heroMeta, theme, bold = true), maxLines = 1)
                LowSpace(strip)
            }
        }
        UsedBar(strip, drain, if (compact) COMPACT_BAR else BAR, scale, Modifier.fillMaxWidth(), unknown)
        // A full legend wider than its screen wraps rather than cut a kind off mid-word. One screen's stays one line:
        // a second would take the height its list needs to show the focused row's cost line.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically,
            maxLines = if (compact) 1 else Int.MAX_VALUE) {
            if (compact) {
                BasicText(StorageLookCopy.used(strip), style = storageStyle(theme.onBackground, design.type.hint, theme, bold = true), maxLines = 1, softWrap = false)
                LowSpace(strip)
            }
            // Kinds under 1% of the used space step out, so the legend keeps to one line and the card above keeps its facts.
            storageLegend(strip, unknown, minShare = LEGEND_MIN_SHARE, keepNamed = !compact).forEach { segment ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).clip(design.shape.control()).background(segmentColor(segment.kind, theme)))
                    BasicText(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = theme.muted)) { append(segment.kind.label + "  ") }
                            withStyle(SpanStyle(color = theme.onBackground, fontWeight = design.type.strongWeight)) { append(StorageLookCopy.segmentSize(segment, segment.kind in unknown)) }
                        },
                        style = storageStyle(theme.muted, design.type.hint, theme),
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

/** An SD card on one line: its free space in words, its own slimmer bar of what is used, and how much that is. */
@Composable
private fun CardStrip(strip: StorageStrip, drain: Float, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        BasicText(usedAndFree(strip, theme), style = storageStyle(theme.onBackground, theme.style.type.hint, theme, bold = true), maxLines = 1)
        // Both bars show what is used, at its own scale. A card with next to nothing on it has nothing to show, so it has words only.
        if (strip.nearlyEmpty) Spacer(Modifier.weight(1f)) else UsedBar(strip, drain, SD_BAR, scale, Modifier.weight(1f))
        LowSpace(strip)
    }
}

/**
 * Only when space runs low: how full the whole volume is, in the attention colour. With room to
 * spare the words say enough, and a meter near zero only looked like a slider.
 */
@Composable
private fun LowSpace(strip: StorageStrip) {
    if (!strip.capacity.attention) return
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val share = (strip.usedBytes.toFloat() / strip.capacity.totalBytes.coerceAtLeast(1)).coerceIn(0f, 1f)
    Box(
        Modifier.size(METER_W, METER_H).clip(design.shape.control()).background(theme.onBackground.copy(alpha = design.menu.quickTileAlpha))
            .drawBehind { drawRoundRect(design.colors.attention, size = Size(size.width * share, size.height), cornerRadius = CornerRadius(size.height * design.shape.round)) },
    )
}

/**
 * What is used, segmented by kind at true shares of the used total. Checked bytes lift out of
 * their segment, striped, and as [drain] goes to 1 they shrink away, leaving the bar's end lit
 * in the hold's ink as space given back.
 */
@Composable
private fun UsedBar(strip: StorageStrip, drain: Float, bar: Dp, scale: Float, modifier: Modifier, unknown: Set<StorageSegmentKind> = emptySet()) {
    val theme = LocalFoldTheme.current.theme
    // A volume with next to nothing on it shows an empty track; split, a few megabytes would fill the bar.
    val used = strip.segments.filter { it.kind != StorageSegmentKind.Free }.takeUnless { strip.nearlyEmpty }.orEmpty()
    val total = used.sumOf { it.bytes }.coerceAtLeast(1).toFloat()
    // Every kind always has a segment. While sizes are arriving, a kind's first size or an estimate still growing
    // ("≈" in the legend), the bar takes each at once, so it never draws as grey "Android and other" what the legend
    // already names; settled changes, as a delete landing, ease.
    val arrived = remember { HashSet<StorageSegmentKind>() }
    val fresh = used.any { it.kind != StorageSegmentKind.Other && it.kind !in unknown && (it.measuring || it.bytes > 0 && it.kind !in arrived) }
    androidx.compose.runtime.SideEffect { used.forEach { if (it.bytes > 0 && it.kind !in unknown) arrived += it.kind } }
    val now = rememberUpdatedState(fresh)
    val solids = USED_KINDS.map { kind ->
        val segment = used.firstOrNull { it.kind == kind }
        val target = rememberUpdatedState(((segment?.bytes ?: 0L) - (segment?.checkedBytes ?: 0L)) / total)
        val eased = motionState(target.value, theme.motion.arrive(theme.motion.durationTravel, scale), snap = fresh)
        // Read in the draw: on the frame a size arrives the bar shows it, not the frame after the snap lands.
        remember { object : State<Float> { override val value: Float get() = if (now.value) target.value else eased.value } }
    }
    val lifts = USED_KINDS.map { kind ->
        eased((used.firstOrNull { it.kind == kind }?.checkedBytes ?: 0L) / total, theme.motion.durationFocus, scale)
    }
    val drained = rememberUpdatedState(drain)
    // A kind not measured yet is faint track, not colour: a bar of what isn't known mustn't read as a full disk.
    val colors = USED_KINDS.map { if (it in unknown) theme.onBackground.copy(alpha = theme.style.menu.quickTileAlpha) else segmentColor(it, theme) }
    Box(modifier.height(bar + LIFT).drawBehind { drawBar(solids, lifts, drained.value, colors, bar.toPx(), LIFT.toPx(), theme) })
}

private val USED_KINDS = StorageSegmentKind.entries.filter { it != StorageSegmentKind.Free }

/** "90.9 GB used · 920 GB free of 1 TB → 928 GB", the SD card's led by its name: what the bar shows, then the whole disk. */
private fun usedAndFree(strip: StorageStrip, theme: Theme): AnnotatedString = buildAnnotatedString {
    if (strip.volume == StorageVolume.SdCard) withStyle(SpanStyle(color = theme.muted)) { append("${StorageVolume.SdCard.label} · ") }
    append(StorageLookCopy.used(strip))
    withStyle(SpanStyle(color = theme.muted)) { append("  ·  ") }
    append(freeLabel(strip.copy(volume = StorageVolume.Internal), theme, total = true))
}

/** "920 GB free of 942 GB", the free part bold, and " → 928 GB" in the focus colour while something is checked. */
private fun freeLabel(strip: StorageStrip, theme: Theme, total: Boolean): AnnotatedString = buildAnnotatedString {
    val design = theme.style
    val freeInk = if (strip.capacity.attention && strip.volume == StorageVolume.Internal) design.colors.attention else theme.onBackground
    if (strip.volume == StorageVolume.SdCard) withStyle(SpanStyle(color = theme.muted)) { append("${StorageVolume.SdCard.label} · ") }
    withStyle(SpanStyle(color = freeInk)) { append(StorageCopy.free(strip.capacity.freeBytes)) }
    if (total) withStyle(SpanStyle(color = theme.muted, fontWeight = design.type.bodyWeight)) { append(" of " + StorageCopy.size(strip.capacity.totalBytes)) }
    if (strip.previewBytes > 0) withStyle(SpanStyle(color = theme.focus)) { append("  " + StorageLookCopy.freeAfter(strip.capacity.freeBytes, strip.previewBytes)) }
}

private fun segmentColor(kind: StorageSegmentKind, theme: Theme): Color = when (kind) {
    // Flat neutral grey, plainly brighter than the bare track of free space: stripes only ever mean "about to be freed".
    StorageSegmentKind.Other -> theme.onBackground.copy(alpha = OTHER_ALPHA)
    StorageSegmentKind.Free -> theme.onBackground.copy(alpha = theme.style.menu.quickTileAlpha)
    else -> theme.style.collections.color(storageSegmentTint(kind)!!)
}

/**
 * The used bar: each segment's unchecked part solid, then its checked part lifted and striped,
 * shrinking with [drain]. What it gives up is lit at the bar's end, in the hold's ink.
 */
private fun DrawScope.drawBar(solids: List<State<Float>>, lifts: List<State<Float>>, drain: Float, colors: List<Color>, bar: Float, lift: Float, theme: Theme) {
    val width = size.width
    val top = lift
    val round = bar * theme.style.shape.round
    val outline = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(0f, top, width, top + bar), CornerRadius(round))) }
    // A kind too small to see keeps a sliver, and checked bytes a tab, so both still read; the rest share what is left.
    val minSolid = MIN_SEGMENT.dp.toPx()
    val minLift = MIN_LIFTED.dp.toPx()
    val solidWidths = solids.map { if (it.value > 0f) maxOf(it.value * width, minSolid) else 0f }
    val liftWidths = lifts.map { if (it.value > 0f) maxOf(it.value * width, minLift) else 0f }
    val fit = (width / (solidWidths.sum() + liftWidths.sum()).coerceAtLeast(1f)).coerceAtMost(1f)
    var x = 0f
    val raised = ArrayList<Triple<Float, Float, Color>>()
    clipPath(outline) {
        drawRect(theme.onBackground.copy(alpha = theme.style.menu.quickTileAlpha), topLeft = Offset(0f, top), size = Size(width, bar))
        colors.indices.forEach { index ->
            val solid = solidWidths[index] * fit
            if (solid > 0f) drawRect(colors[index], topLeft = Offset(x, top), size = Size(solid, bar))
            x += solid
            val raisedWidth = liftWidths[index] * fit * (1f - drain)
            if (raisedWidth > 0.5f) raised += Triple(x, raisedWidth, colors[index])
            // The lifted part leaves its room in the bar as a faint slot.
            if (raisedWidth > 0f) drawRect(colors[index].copy(alpha = SLOT_ALPHA), topLeft = Offset(x, top), size = Size(raisedWidth, bar))
            x += raisedWidth
            // A hairline in the page's colour between neighbours.
            if (solid + raisedWidth > 0f) drawRect(theme.background, topLeft = Offset(x - SEAM / 2f, top), size = Size(SEAM, bar))
        }
        // What the hold has drained so far simply leaves the bar: its end is bare track, used no more.
    }
    raised.forEach { (left, w, color) -> drawLifted(left, w, top - lift, bar, round, color, theme) }
}

/** A checked part, raised above its slot: its colour, striped, with a soft shadow under it. */
private fun DrawScope.drawLifted(left: Float, w: Float, top: Float, bar: Float, round: Float, color: Color, theme: Theme) {
    val corner = CornerRadius(minOf(round, LIFT_CORNER.dp.toPx(), w / 2f))
    drawRoundRect(theme.style.colors.scrim.copy(alpha = 0.35f), topLeft = Offset(left, top + bar * 0.5f), size = Size(w, bar), cornerRadius = corner)
    val shape = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(left, top, left + w, top + bar), corner)) }
    clipPath(shape) {
        drawRect(lerp(color, theme.style.colors.shine, 0.18f), topLeft = Offset(left, top), size = Size(w, bar))
        val step = bar * 0.9f
        var sx = left - bar
        while (sx < left + w + bar) {
            drawLine(color, Offset(sx, top + bar), Offset(sx + bar, top), strokeWidth = step * 0.45f)
            sx += step
        }
    }
    drawRoundRect(theme.style.colors.shine.copy(alpha = 0.5f), topLeft = Offset(left, top), size = Size(w, bar), cornerRadius = corner, style = Stroke(1.dp.toPx()))
}

/**
 * The bottom screen is the list: the head pill, the tabs between L2 and R2, one card of items
 * largest first under a gliding focus ring, and the keys. With one screen, the head also carries
 * the free space and the capacity strip sits under the tabs.
 */
@Composable
internal fun StorageBottom(app: FoldcadeApp, page: StoragePage, single: Boolean, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val shell = app.shell
    val model = shell.model
    val back = promptKeyOf(model.faceMap.backKey) ?: PromptKey.FaceB
    val press = { meaning: Meaning -> dispatch(shell.touchStorage(meaning, screen)) }
    val holdingNow = model.deleteHold?.row is app.foldcade.language.Row.StorageDelete
    // Once per page and hold state, not on every tick of the hold's progress, and shared by the head and the strip.
    val strips = remember(page, holdingNow) { storageSegments(page, holdingNow) }
    Box(Modifier.fillMaxSize().background(theme.background.copy(alpha = 1f))) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = design.saves.edgeDp.dp, vertical = BOTTOM_EDGE_V),
            verticalArrangement = Arrangement.spacedBy(BOTTOM_GAP),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeadPill(back, enabled = !page.deleting, scale = scale) { press(Meaning.Back) }
                Spacer(Modifier.weight(1f))
                val internal = page.capacity[StorageVolume.Internal]
                val head = strips.firstOrNull { it.volume == StorageVolume.Internal }
                // A message takes the head's empty end, where it covers no row; with one screen it stands in for the free space while it shows.
                // With two screens the top card already says why the focused row is locked; its lock shakes instead.
                val chip = page.message?.takeUnless { !single && it == page.focused?.lockedReason } ?: if (single) "" else null
                SlideSwap(target = chip, scale = scale, distance = 16.dp, vertical = true, direction = { _, to -> if (to.isNullOrEmpty()) -1 else 1 }) { shown ->
                    when {
                        !shown.isNullOrEmpty() -> {
                            // Led by its symbol, as a cost line is: what came back, what failed, or why a row is locked.
                            val kind = storageMessageKind(shown)
                            val (mark, attention) = when (kind) {
                                StorageMessageKind.Freed -> StorageMark.Returns to false
                                StorageMessageKind.Failed -> StorageMark.Gone to true
                                StorageMessageKind.Reason -> StorageMark.Locked to (page.focused?.status?.attention == true)
                            }
                            val fill = if (kind == StorageMessageKind.Failed) lerp(theme.surface, design.colors.attention, MESSAGE_ATTENTION_TINT)
                                else lerp(theme.surface, theme.onBackground, design.settings.cardLift * 2)
                            Box(
                                Modifier.widthIn(max = MESSAGE_MAX).clip(RoundedCornerShape(design.shape.toastCornerDp.dp)).background(fill)
                                    .border(design.settings.borderDp.dp, theme.onBackground.copy(alpha = design.dialog.borderAlpha), RoundedCornerShape(design.shape.toastCornerDp.dp))
                                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                            ) {
                                // A partial delete says only what happened here, in one line, so the head never grows; what was
                                // left and where to look has its own room, on the top screen or at the card's foot with one screen.
                                CostLine(mark, storageFailureNote(shown)?.summary ?: shown, attention, theme, design.type.hint, lines = 2, icon = COST_ROW_ICON)
                            }
                        }
                        single && internal != null && head != null -> BasicText(
                            // With one screen, the head carries the free space, and what a delete would make it.
                            freeLabel(head, theme, total = false),
                            Modifier.clip(design.shape.control()).background(theme.surface).padding(horizontal = 16.dp, vertical = 8.dp),
                            style = storageStyle(if (internal.attention) design.colors.attention else theme.onBackground, design.type.hint, theme, bold = true),
                            maxLines = 1,
                        )
                    }
                }
            }
            // With one screen, as wide as the top's, the tabs and their L2 and R2 sit together in the middle rather
            // than the glyphs at the far ends with a wide gap; the bottom's own width keeps them spread to its edges.
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PillCarousel(
                    labels = StorageTab.entries.map { it.label },
                    chosen = page.tab.ordinal,
                    style = storageStyle(theme.muted, design.type.dialogBody, theme, bold = true),
                    scale = scale,
                    modifier = if (single) Modifier else Modifier.fillMaxWidth(),
                    onTap = { shell.touchStorageTab(StorageTab.entries[it]) },
                    fills = !single,
                )
            }
            if (single) CapacityStrips(page, strips, holdingNow, model.deleteProgress, compact = true, scale = scale)
            val card = RoundedCornerShape(design.metrics.cardCornerDp.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(card)
                    .background(cardFill(theme, design.settings.cardLift))
                    .border(design.settings.borderDp.dp, theme.onBackground.copy(alpha = design.settings.borderAlpha), card),
            ) {
                // Each tab slides in from the side the tabs went; its page is kept, so the leaving one shows its own rows.
                SlideSwap(
                    target = page,
                    scale = scale,
                    distance = 40.dp,
                    vertical = false,
                    direction = { from, to -> to.tab.compareTo(from.tab) },
                    key = { it.tab },
                ) { shown ->
                    when {
                        shown.tab == StorageTab.Apps && shown.usageAccessMissing -> {
                            // Only while Apps is still asking: the card sliding away after L2 or R2 must not act on the tab that came in.
                            val ask = { if (shell.model.storage?.let { it.tab == StorageTab.Apps && it.usageAccessMissing } == true) press(Meaning.Activate) }
                            CardNote(StorageLookCopy.tabSymbol(StorageTab.Apps), StorageCopy.usage, pulse = false, scale = scale,
                                modifier = Modifier.hostPress { ask() }) {
                                CardButton(app, StorageCopy.allow, scale) { ask() }
                            }
                        }
                        // Waiting breathes as a busy tile's mark does, in the focus colour, so a long wait never looks stuck.
                        shown.rows.isEmpty() && shown.measuring -> {
                            val more = StorageLookCopy.measuringMore(shown.tab)
                            CardNote(StorageLookCopy.tabSymbol(shown.tab), StorageLookCopy.measuring(shown.tab), pulse = true, scale = scale, busy = true,
                                action = more?.let { line -> {
                                    BasicText(line, style = storageStyle(theme.muted, design.type.hint, theme).copy(textAlign = TextAlign.Center))
                                } })
                        }
                        shown.rows.isEmpty() -> CardNote(StorageLookCopy.tabSymbol(shown.tab), StorageCopy.empty(shown.tab), pulse = false, scale = scale)
                        else -> StorageList(app, shown, live = shown.tab == page.tab, single, screen, scale, dispatch)
                    }
                }
                // With one screen there is no top card, so what a partial delete left behind rises at the card's foot, over
                // the rows there, and leaves with the message; nothing above it moves.
                if (single) {
                    val failure = presence(page.message?.let(::storageFailureNote), theme.motion.durationFocus, scale)
                    failure.shown?.let { note ->
                        Box(Modifier.fillMaxSize().padding(BASKET_INSET), contentAlignment = Alignment.BottomCenter) {
                            Box(
                                Modifier.fillMaxWidth().rise { failure.progress.value }
                                    .clip(RoundedCornerShape(design.shape.toastCornerDp.dp))
                                    .background(lerp(theme.surface, design.colors.attention, MESSAGE_ATTENTION_TINT))
                                    .border(design.settings.borderDp.dp, theme.onBackground.copy(alpha = design.dialog.borderAlpha), RoundedCornerShape(design.shape.toastCornerDp.dp))
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) { FailureNote(note, theme, design.type.hint, Modifier) }
                        }
                    }
                }
                // With one screen there is no top to explain the hold, so the basket rises over the list while X is
                // held. It stays inside the card, under the strip, so the strip stays in sight and drains with the hold.
                val holdingHere = single && model.deleteHold?.row is app.foldcade.language.Row.StorageDelete
                val held = remember(page, holdingHere) { storageBasket(page, holdingHere).takeIf { holdingHere && it.items.isNotEmpty() } }
                val full = presence(held, theme.motion.durationFocus, scale)
                full.shown?.let { shown ->
                    Box(Modifier.fillMaxSize().background(theme.background.copy(alpha = design.saves.backdropDim * full.progress.value)).padding(BASKET_INSET),
                        contentAlignment = Alignment.Center) {
                        BasketCard(app, shown, if (holdingHere) model.deleteProgress else 0f, Modifier.fillMaxWidth().rise { full.progress.value }, compact = true)
                    }
                }
            }
            Hints(app, page, screen, scale, dispatch)
        }
    }
}

/** The keys under the card. A, Y and B tap as they press; X is held, by touch as by the controller, and fills as it is. */
@Composable
private fun Hints(app: FoldcadeApp, page: StoragePage, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val shell = app.shell
    val model = shell.model
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val motion = theme.motion
    val keys = actionFaces(model.faceMap)
    val hold = keys.bottomGlyph
    val options = keys.optionsGlyph
    val back = promptKeyOf(keys.back) ?: PromptKey.FaceB
    val shake = remember { Animatable(0f) }
    LaunchedEffect(model.deleteShake) {
        if (model.deleteShake == 0) return@LaunchedEffect
        withContext(SteadyMenu) {
            shake.snapTo(-design.motion.shakePx)
            shake.animateTo(design.motion.shakePx, motion.playful(motion.durationShort, scale))
            shake.animateTo(0f, motion.playful(motion.durationShort, scale))
        }
    }
    val holding = model.deleteHold?.row is app.foldcade.language.Row.StorageDelete
    Row(
        Modifier.fillMaxWidth().height(HINT_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hints = remember(page, model.faceMap) { storageHints(page, model.faceMap) }
        hints.forEach { hint ->
            val modifier = when (hint.key) {
                hold -> Modifier
                    .graphicsLayer { translationX = shake.value }
                    .drawBehind {
                        if (!holding) return@drawBehind
                        val pad = 6.dp.toPx()
                        drawRoundRect(
                            theme.focus.copy(alpha = design.menu.holdAlpha),
                            topLeft = Offset(-pad, -pad / 2f),
                            size = Size((size.width + pad * 2) * motion.holdFill(model.deleteProgress), size.height + pad),
                            cornerRadius = CornerRadius(size.height),
                        )
                    }
                    .pointerInput(screen) {
                        detectTapGestures(onPress = {
                            dispatch(shell.touchStorageDelete(true, screen))
                            try { dispatch(shell.touchStorageDelete(false, screen, canceled = !tryAwaitRelease())) }
                            finally { shell.cancelDeleteHold(shell.inputWindow(screen)) }
                        })
                    }
                options -> Modifier.hostPress { dispatch(shell.touchStorage(Meaning.Options, screen)) }
                PromptKey.L2 -> Modifier.hostPress { dispatch(shell.touchStorage(Meaning.MoveLeft, screen)) }
                PromptKey.R2 -> Modifier.hostPress { dispatch(shell.touchStorage(Meaning.MoveRight, screen)) }
                back -> Modifier.hostPress { dispatch(shell.touchStorage(Meaning.Back, screen)) }
                else -> Modifier.hostPress { dispatch(shell.touchStorage(Meaning.Activate, screen)) }
            }
            Row(modifier) { HintWord(model, hint) }
        }
    }
}

/**
 * The tab's items, largest first, each the same height so the card shows whole rows. One ring
 * glides to the focused item; it follows the item, not its place, through a re-sort, and a
 * deleted row fades out as the rows under it close the gap.
 */
@Composable
private fun StorageList(app: FoldcadeApp, page: StoragePage, live: Boolean, single: Boolean, screen: HostScreen, scale: Float, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val rows = page.rows
    val focusIndex = rows.indexOfFirst { it.id == page.focus }
    val reach = ringReach()
    val pad = reach + CARD_INSET
    val marks = rows.any { it.rowMark != StorageRowMark.None }
    val rects = remember { RowRects() }
    val density = LocalDensity.current
    // The rows start at the card's top on both layouts: the space a short list leaves goes below, so the first row
    // never moves when the list grows long enough to scroll.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val pitch = ROW_HEIGHT + ROW_GAP
        // With one screen the focused row is a line taller; the card keeps room for it so rows stay whole.
        val extra = if (single) COST_ROW else 0.dp
        val fits = ((maxHeight - pad * 2 + ROW_GAP - extra) / pitch).toInt().coerceAtLeast(1)
        val height = if (rows.size <= fits) maxHeight else (pitch * fits - ROW_GAP + pad * 2 + extra).coerceAtMost(maxHeight)
        val padPx = with(density) { pad.toPx() }
        // Coming back from Saves, or to a tab, the list starts where scrolling to its focused row would have left
        // it: as low in the card as the row can sit whole, so a short list returns as it was rather than scrolled.
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - fits + 1).coerceAtLeast(0))
        val looking = page.tab == StorageTab.Games && page.measuring && page.settled[StorageTab.Games] == null
        LaunchedEffect(page.focus, focusIndex, height, looking) {
            if (focusIndex < 0) return@LaunchedEffect
            // On the last row while Games is still looking, the line under it comes into view with it.
            @Suppress("NAME_SHADOWING") val focusIndex = if (looking && focusIndex == rows.lastIndex) focusIndex + 1 else focusIndex
            // With one screen the focused row grows by its cost line as focus arrives; measure it once it has.
            // A list just made (back from Saves, or a tab come round) has no layout yet; wait for it, or the row would
            // look unseen and the list would jump to put it at the top.
            if (single || state.layoutInfo.visibleItemsInfo.isEmpty()) androidx.compose.runtime.withFrameNanos { }
            val info = state.layoutInfo
            val shown = info.visibleItemsInfo.firstOrNull { it.index == focusIndex }
            if (shown == null) {
                // Off the card: bring it in from the side it is on, no further.
                state.scrollToItem(if (focusIndex < state.firstVisibleItemIndex) focusIndex else (focusIndex - fits + 1).coerceAtLeast(0))
                return@LaunchedEffect
            }
            // The content starts after the card's padding; keep the focused row inside it, whole.
            val end = info.viewportEndOffset - info.viewportStartOffset - padPx * 2
            val delta = when {
                shown.offset < 0 -> shown.offset.toFloat()
                shown.offset + shown.size > end -> shown.offset + shown.size - end
                else -> 0f
            }
            if (delta != 0f) state.animateScrollBy(delta, theme.motion.arrive(theme.motion.durationSelect, scale))
        }
        // Where the whole rows start and end. Past them the card shows nothing, so a row the edge would cut, as the one
        // under a focused row grown by its cost line on one screen, never shows as sliced letters; the edges glide
        // with the scroll rather than popping.
        val wholeTop by remember(state, padPx) { derivedStateOf { wholeRows(state, padPx)?.first ?: padPx } }
        val wholeBottom by remember(state, padPx) { derivedStateOf { wholeRows(state, padPx)?.second ?: -padPx } }
        var edgesPlaced by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }; edgesPlaced = true }
        val glideTop by motionState(wholeTop, theme.motion.arrive(theme.motion.durationSelect, scale), snap = !edgesPlaced)
        val glideBottom by motionState(wholeBottom, theme.motion.arrive(theme.motion.durationSelect, scale), snap = !edgesPlaced)
        val edges = remember { ListEdges() }
        edges.top = glideTop
        edges.bottom = glideBottom
        // A touch scroll that leaves the focused row out of sight moves focus to the nearest row still whole, so X never
        // arms a delete for a row the player can't see. Keys scroll to keep focus in sight, so after them it stays put.
        val shownRows by androidx.compose.runtime.rememberUpdatedState(rows)
        val shownFocus by androidx.compose.runtime.rememberUpdatedState(page.focus)
        LaunchedEffect(state, live) {
            if (!live) return@LaunchedEffect
            var scrolling = false
            snapshotFlow { state.isScrollInProgress }.collect { now ->
                if (scrolling && !now) {
                    val whole = wholeIndices(state, padPx).filter { it < shownRows.size }
                    val at = shownRows.indexOfFirst { it.id == shownFocus }
                    if (whole.isNotEmpty() && at >= 0 && at !in whole) whole.minByOrNull { kotlin.math.abs(it - at) }?.let { app.shell.focusStorageRow(shownRows[it].id) }
                }
                scrolling = now
            }
        }
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .height(height)
                // The ring sits outside the fade, so it shows whole even where it reaches into the card's padding.
                .rowHighlight(rects, page.focus.takeIf { live && focusIndex >= 0 }, ring = live, scale = scale)
                .lazyFade(state, { edges.top }, { edges.bottom }),
            state = state,
            contentPadding = PaddingValues(pad),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            itemsIndexed(rows, key = { _, it -> it.id }) { index, item ->
                StorageRow(
                    app, item, item.id in page.checked, focused = live && item.id == page.focus, marks = marks, costLine = single && live && item.id == page.focus,
                    nudge = page.lockNudge, scale = scale,
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = null,
                            placementSpec = theme.motion.placement(theme.motion.durationSelect, scale),
                            fadeOutSpec = theme.motion.dissolve(theme.motion.durationFocus, scale),
                        )
                        .rowRect(rects, item.id)
                        // A row the edge hides, or one on a tab sliding away, takes no tap: only what the player can see acts.
                        .hostPress { if (live && index in wholeIndices(state, padPx)) dispatch(app.shell.touchStorageItem(item.id, screen)) },
                )
            }
            // Games' first look through the game folders can take a while after the RomM rows are in; until it is done
            // the list says it is still looking, so it doesn't look finished with the player's own games missing.
            if (looking) {
                // It moves straight to its place under a row that just arrived, rather than gliding down over it.
                item(key = LOOKING_KEY) { StillLooking(scale, Modifier.animateItem(fadeInSpec = null, placementSpec = null,
                    fadeOutSpec = theme.motion.dissolve(theme.motion.durationFocus, scale))) }
            }
        }
    }
}

/** The quiet line under a list still being looked for: the tab's mark breathing as a busy tile's does, and the words. */
@Composable
private fun StillLooking(scale: Float, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val motion = theme.motion
    val breath = if (!motion.reduced(scale)) rememberInfiniteTransition(label = "looking").animateFloat(SHIMMER_LOW, 1f, motion.pulse(scale), label = "looking") else null
    Row(
        modifier.fillMaxWidth().height(LOOKING_HEIGHT).padding(horizontal = ROW_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    ) {
        Box(Modifier.size(FACT_ICON).graphicsLayer { alpha = breath?.value ?: 1f }, contentAlignment = Alignment.Center) {
            SymbolIcon(StorageLookCopy.tabSymbol(StorageTab.Games), 1f, theme.focus)
        }
        BasicText(StorageLookCopy.lookingInFolders, style = storageStyle(theme.muted, theme.style.type.hint, theme), maxLines = 1)
    }
}

/**
 * One item at one height: its check, lock, or nothing; its picture; its name over the deciding
 * facts, with an exception in its colour; and its size, bold at the end, breathing while measured.
 */
@Composable
private fun StorageRow(app: FoldcadeApp, item: StorageItem, checked: Boolean, focused: Boolean, marks: Boolean, costLine: Boolean, nudge: Int, scale: Float, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    // A on a locked row: the row shakes, each time, as the hold's hint does for a hold let go too soon.
    val shake = remember { Animatable(0f) }
    var nudged by remember { mutableStateOf(nudge) }
    LaunchedEffect(nudge) {
        val fresh = nudge != nudged
        nudged = nudge
        if (!fresh || !focused || item.rowMark != StorageRowMark.Lock) return@LaunchedEffect
        // A whole row is wider than a hint, so it travels a little further to read as the same "no".
        val reach = design.motion.shakePx * ROW_SHAKE
        withContext(SteadyMenu) {
            shake.snapTo(-reach)
            shake.animateTo(reach, theme.motion.playful(theme.motion.durationShort, scale))
            shake.animateTo(0f, theme.motion.playful(theme.motion.durationShort, scale))
        }
    }
    val lit = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    val lift = bouncy(if (focused) 1f else 0f, scale)
    val rest = design.menu.labelRestAlpha
    // With one screen there is no top card, so the focused row says what deleting it costs, or why it is locked, on a line of its own.
    val line = item.costLine.takeIf { costLine }
    // The rows under it move with the list's own placement motion as the line comes and goes. TalkBack hears whether a
    // row is checked; deleting stays the hold, which is the confirmation, so there is no action for it here.
    // A on a locked row shakes the whole row, as the hold's hint shakes when let go early: a lock alone is too small to see move.
    Column(modifier.fillMaxWidth().graphicsLayer { translationX = shake.value }.semantics(mergeDescendants = true) {
        if (item.rowMark == StorageRowMark.Check) {
            selected = checked
            stateDescription = StorageLookCopy.checkState(checked)
        }
    }) {
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT).padding(horizontal = ROW_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (marks) {
            Box(Modifier.size(design.controls.checkSizeDp.dp), contentAlignment = Alignment.Center) {
                when (item.rowMark) {
                    // Its circle shows once the row can be checked, as the A hint does, so the two never disagree; the room
                    // for it is kept, so nothing moves when it appears.
                    StorageRowMark.Check -> {
                        val ready by eased(if (item.deletable || checked) 1f else 0f, theme.motion.durationFocus, scale)
                        Box(Modifier.graphicsLayer { alpha = ready }) { CheckMark(checked, focused, scale) }
                    }
                    // One quiet mark for every lock, a filled disc rather than the ring a check fills: this one can't be checked.
                    // Why is the subline's word, and A says it in full.
                    StorageRowMark.Lock -> Box(
                        Modifier.fillMaxSize().clip(design.shape.control())
                            .background(theme.onBackground.copy(alpha = design.menu.quickTileAlpha)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (item.status?.attention == true) {
                            val cloud = themeIcon("badge.unsynced", R.drawable.ic_badge_unsynced)
                            Image(cloud.painter, contentDescription = null, colorFilter = cloud.tint(design.colors.attention), modifier = Modifier.fillMaxSize(LOCK_FILL))
                        } else SymbolIcon("hourglass", LOCK_FILL, theme.muted)
                    }
                    StorageRowMark.None -> Unit
                }
            }
        }
        Box(
            Modifier
                .size(THUMB)
                .lifted(lit, lift, grow = design.menu.artGrow, rest = design.menu.artRestAlpha)
                .clip(RoundedCornerShape(design.shape.thumbCornerDp.dp / 2))
                .background(theme.onBackground.copy(alpha = design.menu.quickTileAlpha)),
            contentAlignment = Alignment.Center,
        ) { ItemArt(app, item, big = false, Modifier.fillMaxSize()) }
        // A row with no subline yet centres its name on the size beside it; when the subline arrives the name glides up.
        Column(Modifier.weight(1f).animateContentSize(theme.motion.resize(theme.motion.durationFocus, scale)),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            BasicText(
                item.name,
                modifier = Modifier.graphicsLayer { alpha = rest + (1f - rest) * lit.value },
                style = storageStyle(theme.onBackground, design.type.menuRow, theme, bold = true),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val facts = subline(item, theme)
            if (facts.isNotEmpty()) BasicText(facts, style = storageStyle(theme.muted, design.type.hint, theme), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SizeText(item, design.type.menuRow, display = false, scale = scale)
    }
    if (line != null) {
        val indent = ROW_PAD + (if (marks) design.controls.checkSizeDp.dp + 14.dp else 0.dp) + THUMB + 14.dp
        Box(Modifier.fillMaxWidth().padding(start = indent, end = ROW_PAD, bottom = COST_ROW_PAD)) {
            CostLine(item.mark, line, item.status?.attention == true, theme, design.type.hint, lines = COST_ROW_LINES, icon = COST_ROW_ICON)
        }
    }
    }
}

/** The subline's facts, with an exception (only copy, a save lock) in the attention colour. */
private fun subline(item: StorageItem, theme: Theme): AnnotatedString = buildAnnotatedString {
    val exception = item.exception
    item.subline().forEachIndexed { index, part ->
        if (index > 0) append(" · ")
        // The status may carry its own words, as a save lock naming its emulator; it is the part that matches statusLabel.
        if (exception != null && part == item.statusLabel && exception.attention) withStyle(SpanStyle(color = theme.style.colors.attention)) { append(part) }
        else append(part)
    }
}

/** Where each row is on the screen, so one highlight can find the focused item wherever the list has put it. */
private class RowRects {
    val rows = mutableStateMapOf<String, Rect>()
    /** Which composed row last placed each id, so a row composed again isn't erased by the one it replaced. */
    val owners = HashMap<String, Any>()
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
private fun Modifier.rowRect(rects: RowRects, id: String): Modifier {
    val owner = remember { Any() }
    // The list can compose a row again before the old one is disposed; only the row that placed the rect removes it,
    // or the focused row would lose its rect, and its ring, until it next moved.
    DisposableEffect(id) {
        onDispose {
            if (rects.owners[id] === owner) {
                rects.owners.remove(id)
                rects.rows.remove(id)
            }
        }
    }
    return onGloballyPositioned { coordinates: LayoutCoordinates ->
        val rect = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
        rects.owners[id] = owner
        if (rects.rows[id] != rect) rects.rows[id] = rect
    }
}

/**
 * The menus' lit glass and focus ring behind the focused row. A scroll carries it with its row at
 * once; a new focus glides it there from where it was, with the menus' bounce.
 */
@Composable
private fun Modifier.rowHighlight(rects: RowRects, focus: String?, ring: Boolean, scale: Float): Modifier {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val motion = theme.motion
    val glide = remember { Animatable(0f) }
    val drawn = remember { floatArrayOf(Float.NaN) }
    val current = rememberUpdatedState(focus)
    LaunchedEffect(Unit) {
        var last: String? = null
        snapshotFlow { current.value?.let { id -> id to rects.rows[id] } }.collect { pair ->
            val (id, rect) = pair ?: return@collect
            if (rect == null) return@collect
            if (id != last) {
                val from = drawn[0]
                last = id
                if (!from.isNaN()) {
                    val top = rect.top - rects.origin.y
                    launch {
                        withContext(SteadyMenu) {
                            glide.snapTo(from - top)
                            glide.animateTo(0f, motion.playful(motion.durationSelect, scale))
                        }
                    }
                }
            }
        }
    }
    val present = focus != null && rects.rows[focus] != null
    // The first time there is a row to light, the ring is simply there; easing it in left fresh rows unfocused for a moment.
    var lit by remember { mutableStateOf(false) }
    LaunchedEffect(present) {
        if (!present) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        lit = true
    }
    val shown by motionState(if (present) 1f else 0f, motion.arrive(motion.durationFocus, scale), snap = !lit)
    val ringShown by motionState(if (ring) 1f else 0f, motion.arrive(motion.durationFocus, scale), snap = !lit)
    val focusRing = remember(theme) { FocusRing(theme) }
    return onGloballyPositioned { rects.origin = it.positionInRoot() }.drawBehind {
        val id = current.value ?: return@drawBehind
        val row = rects.rows[id] ?: return@drawBehind
        if (shown <= 0f) return@drawBehind
        val top = row.top - rects.origin.y + glide.value
        drawn[0] = top
        val rect = Rect(Offset(row.left - rects.origin.x, top), row.size)
        val corner = design.shape.highlightCornerDp.dp.toPx()
        drawRoundRect(
            brush = Brush.horizontalGradient(
                listOf(focusRing.highlightStart.copy(alpha = design.menu.highlightStartAlpha * shown), focusRing.highlightEnd.copy(alpha = design.menu.highlightEndAlpha * shown)),
                startX = rect.left, endX = rect.right,
            ),
            topLeft = rect.topLeft, size = rect.size, cornerRadius = CornerRadius(corner, corner),
        )
        if (ringShown > 0f) with(focusRing) { drawFocusRing(corner, alpha = shown * ringShown, bounds = rect) }
    }
}

/** Where the list's whole rows begin and end, in its own pixels; read in the draw so it never recomposes the list. */
private class ListEdges { var top = 0f; var bottom = 0f }

/** The indices of the rows that show whole, between the card's padding. */
private fun wholeIndices(state: LazyListState, padPx: Float): Set<Int> {
    val info = state.layoutInfo
    val span = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val before = -info.viewportStartOffset.toFloat()
    return info.visibleItemsInfo.filter { it.offset >= -1 && it.offset + it.size <= span - before - padPx + 1 }.mapTo(HashSet()) { it.index }
}

/**
 * The top of the first row and the bottom of the last that show whole, in the list's pixels (a negative bottom
 * counts from the list's end), or null when no row shows whole.
 */
private fun wholeRows(state: LazyListState, padPx: Float): Pair<Float, Float>? {
    val info = state.layoutInfo
    val span = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val before = -info.viewportStartOffset.toFloat()
    val whole = info.visibleItemsInfo.filter { it.offset >= -1 && it.offset + it.size <= span - before - padPx + 1 }
    if (whole.isEmpty()) return null
    val top = whole.minOf { it.offset } + before
    val bottom = whole.maxOf { it.offset + it.size } + before
    return top to (bottom - span)
}

/**
 * On an edge with rows beyond it, nothing shows past the whole rows: a row the edge would cut would be a slice of
 * letters. The soft step at [top] and [bottom] falls in the rows' own margins.
 */
private fun Modifier.lazyFade(state: LazyListState, top: () -> Float, bottom: () -> Float): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContentFade(state, top, bottom)

private fun Modifier.drawWithContentFade(state: LazyListState, top: () -> Float, bottom: () -> Float): Modifier = this.then(
    Modifier.drawWithContent {
        drawContent()
        val h = size.height
        if (h <= 0f) return@drawWithContent
        val above = state.canScrollBackward
        val below = state.canScrollForward
        if (!above && !below) return@drawWithContent
        val soft = EDGE_SOFT.toPx()
        val start = (top() - soft / 2f).coerceIn(0f, h / 2f - soft)
        val end = (h + bottom() + soft / 2f).coerceIn(h / 2f + soft, h)
        drawRect(
            Brush.verticalGradient(
                0f to if (above) Color.Transparent else Color.Black,
                start / h to if (above) Color.Transparent else Color.Black,
                (start + soft) / h to Color.Black,
                (end - soft) / h to Color.Black,
                end / h to if (below) Color.Transparent else Color.Black,
                1f to if (below) Color.Transparent else Color.Black,
            ),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    },
)

/** How soft the list's edge is at the whole rows: within a row's own margin and the gap between rows. */
private val EDGE_SOFT = 8.dp

/** The page's name with the Back glyph, as Saves and Settings wear it. A tap goes back, or clears the checks first. */
@Composable
private fun HeadPill(back: PromptKey, enabled: Boolean, scale: Float, onBack: () -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val ready = eased(if (enabled) 1f else 0f, theme.motion.durationFocus, scale)
    Row(
        Modifier
            .clip(theme.style.shape.control())
            .background(theme.surface)
            .hostPress { if (enabled) onBack() }
            .padding(start = 12.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PromptImage(promptGlyph(back), 32.dp, Modifier.graphicsLayer { alpha = theme.style.menu.labelRestAlpha.let { it + (1f - it) * ready.value } })
        BasicText(StorageCopy.title, style = storageStyle(theme.onBackground, theme.style.type.heroTitle, theme, bold = true, display = true), maxLines = 1)
    }
}

/** A size still being measured breathes quietly until its number settles. */
@Composable
private fun Measuring(active: Boolean, scale: Float, content: @Composable () -> Unit) {
    if (!active) { content(); return }
    Pulse(scale, content)
}

@Composable
private fun Pulse(scale: Float, content: @Composable () -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val transition = rememberInfiniteTransition(label = "measuring")
    val breath by transition.animateFloat(SHIMMER_LOW, 1f, theme.motion.pulse(scale), label = "measuring")
    Box(Modifier.graphicsLayer { alpha = breath }) { content() }
}

private fun storageStyle(color: Color, size: TextUnit, theme: Theme, bold: Boolean = false, display: Boolean = false): TextStyle = TextStyle(
    color = color,
    fontSize = size,
    fontFamily = if (display) theme.displayFont else theme.font,
    fontWeight = if (bold) theme.style.type.strongWeight else theme.style.type.bodyWeight,
)

/** The bottom screen's margins, as Saves keeps them. Five rows show in the card on the Thor. */
private val BOTTOM_EDGE_V = 16.dp
private val BOTTOM_GAP = 12.dp
private val HINT_HEIGHT = 28.dp
private val ROW_HEIGHT = 60.dp
private val ROW_GAP = 4.dp
private val ROW_PAD = 12.dp
private val CARD_INSET = 4.dp
private val CARD_PAD = 24.dp
private val THUMB = 44.dp
private const val THUMB_PX = 144
private const val ROW_MARK = 0.8f
private const val ROW_SYMBOL = 0.62f
private const val LOCK_FILL = 0.56f
private const val SHIMMER_LOW = 0.35f
private const val ROW_SHAKE = 1.5f
private const val LOOKING_KEY = "storage:looking"
private val LOOKING_HEIGHT = 44.dp

/** The top screen keeps Saves' margins. */
private val TOP_EDGE_H = 40.dp
private val TOP_EDGE_V = 24.dp
private val TOP_GAP = 32.dp
private val FACT_ICON = 24.dp
private const val ART_SHARE = 0.36f
private const val COVER_PX = 1024
private const val OBJECT_FILL = 0.8f
private const val BIG_SYMBOL = 0.5f
private const val BIG_SIZE = 1.25f
private const val LONG_NAME = 26
private const val LONG_TITLE = 0.82f
private val BASKET_BAR = 6.dp
private val BASKET_ROW = 34.dp
private val BASKET_THUMB = 30.dp
private val BASKET_SIZE = 96.dp
private val BASKET_GAP = 8.dp
private const val BASKET_NAMES = 5
private const val OVERVIEW_SIZE = 2f
private const val OVERVIEW_MARK = 0.42f
private const val BASKET_SINK = 1f

/** The capacity strip. */
private val BAR = 20.dp
private val SD_BAR = 10.dp
private val COMPACT_BAR = 14.dp
private val LIFT = 6.dp
private const val SEAM = 2f
private const val LEGEND_MIN_SHARE = 0.01f
private val MESSAGE_MAX = 360.dp
private val COST_ROW = 48.dp
private const val COST_ROW_LINES = 3
private const val MESSAGE_ATTENTION_TINT = 0.16f
private val COST_ROW_PAD = 10.dp
private val COST_ROW_ICON = 18.dp
private val BASKET_INSET = 6.dp
private val COMPACT_PAD = 18.dp
private const val COMPACT_TITLE = 0.85f
private val METER_W = 64.dp
private val METER_H = 6.dp
private const val MIN_SEGMENT = 4f
private const val MIN_LIFTED = 20f
private const val LIFT_CORNER = 4f
private const val OTHER_ALPHA = 0.38f
private const val SLOT_ALPHA = 0.18f
