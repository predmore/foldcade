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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import app.foldcade.FindSession
import app.foldcade.language.FindCopy
import app.foldcade.language.FindEntry
import app.foldcade.language.KeyFocus
import app.foldcade.language.PlayerChoiceCopy
import app.foldcade.language.PromptKey
import app.foldcade.language.TypingFaces
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Find on the screen with the keys: one strip of results above the controller keyboard.
 * The strip shows the best result first. Its ring lights only once the results have the
 * D-pad, so one ring is lit at a time; the theme may let it rest faintly there while the keys do.
 * Results pop in one after another as they arrive, and a result still there after the next
 * letter glides to its new place rather than popping again. [tile] prepares one result once.
 * Its face draws before the ring and its status after, with the same placement and pop state.
 * [fieldStyle] puts the query, compact, and the filters over the strip,
 * for a screen with no top screen beside it.
 */
@Composable
internal fun FindKeys(
    session: FindSession,
    buttons: TypingFaces,
    held: Set<PromptKey>,
    scale: Float,
    gap: Dp,
    ring: Dp,
    titleBlock: Dp,
    fieldStyle: TextStyle?,
    chipStyle: TextStyle,
    emptyStyle: TextStyle,
    onTapKey: (KeyFocus) -> Unit,
    onTapResult: (Int) -> Unit,
    onTapFilter: (Int) -> Unit,
    tile: @Composable (entry: FindEntry, focused: Boolean, size: Dp, titleWidth: Dp, onClick: () -> Unit) -> TileContent,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        // The strip takes a share of the height and the keys the rest; four results across at most.
        val fromHeight = maxHeight * RESULTS_SHARE - ring * 2 - titleBlock
        val fromWidth = (maxWidth - ring * 2 - gap * (RESULTS_ACROSS - 1)) / RESULTS_ACROSS
        val cell = minOf(fromHeight, fromWidth).coerceAtLeast(MIN_CELL.dp)
        val wide = maxWidth >= FIELD_BESIDE_FILTERS
        Column(Modifier.fillMaxSize()) {
            if (fieldStyle != null) {
                val theme = LocalFoldTheme.current.theme
                val field = @Composable { fieldModifier: Modifier ->
                    TypingField(
                        typing = session.typing.typing,
                        style = fieldStyle,
                        background = theme.surface,
                        scale = scale,
                        modifier = fieldModifier,
                        lead = { Magnifier(theme.muted, with(LocalDensity.current) { fieldStyle.fontSize.toDp() }) },
                        compact = true,
                    )
                }
                if (wide) {
                    // A wide screen puts the filters beside the query, so the keys get the height a second line took.
                    Row(Modifier.fillMaxWidth().padding(horizontal = ring), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        field(Modifier.weight(FIELD_SHARE))
                        FindFilters(session, chipStyle, scale, Modifier.weight(1f - FIELD_SHARE), onTapFilter)
                    }
                } else {
                    field(Modifier.fillMaxWidth().padding(horizontal = ring))
                    FindFilters(session, chipStyle, scale, Modifier.fillMaxWidth().padding(top = 8.dp), onTapFilter)
                }
            }
            ResultStrip(
                session = session,
                cell = cell,
                gap = gap,
                pad = ring,
                titleBlock = titleBlock,
                scale = scale,
                emptyStyle = emptyStyle,
                alone = fieldStyle != null,
                onTap = onTapResult,
                tile = tile,
            )
            ControllerKeyboard(
                typing = session.typing.typing,
                buttons = buttons,
                held = held,
                scale = scale,
                onTap = onTapKey,
                active = !session.onResults,
                modifier = Modifier.weight(1f),
                chipRow = false,
                done = FindCopy.results,
                // With nothing found, Results has nowhere to go, so it looks it.
                doneEnabled = session.results.isNotEmpty(),
                // L2 steps the filters here; a search has no case to shift.
                shiftButton = null,
            )
        }
    }
}

/**
 * The results, side by side, scrolled only as far as the focused one needs. Each keeps its
 * own place as the list changes, so a result that stays slides to where it now sits.
 */
@Composable
private fun ResultStrip(
    session: FindSession,
    cell: Dp,
    gap: Dp,
    pad: Dp,
    titleBlock: Dp,
    scale: Float,
    emptyStyle: TextStyle,
    alone: Boolean,
    onTap: (Int) -> Unit,
    tile: @Composable (entry: FindEntry, focused: Boolean, size: Dp, titleWidth: Dp, onClick: () -> Unit) -> TileContent,
) {
    val theme = LocalFoldTheme.current.theme
    val motion = theme.motion
    val popFrom = theme.style.motion.popFrom
    val density = LocalDensity.current
    val results = session.results
    BoxWithConstraints(Modifier.fillMaxWidth().height(cell + titleBlock + pad * 2)) {
        val pitchPx = with(density) { (cell + gap).toPx() }
        val padPx = with(density) { pad.toPx() }
        val widthPx = with(density) { maxWidth.toPx() }
        val across = max(1, floor((widthPx - padPx * 2 + with(density) { gap.toPx() }) / pitchPx).toInt())
        val focus = if (session.onResults) session.index else 0
        // The first result on screen moves only as far as it must to keep the focus in view.
        val first = remember { IntArray(1) }
        first[0] = when {
            focus < first[0] -> focus
            focus > first[0] + across - 1 -> focus - across + 1
            else -> first[0]
        }.coerceIn(0, max(0, results.size - across))
        val targetFirst = first[0].toFloat()
        val shownFirst by eased(targetFirst, motion.durationTravel, scale)
        // Results centre while there are fewer than fit, and start at the left once they fill it.
        val spare = max(0f, widthPx - padPx * 2 - (results.size * pitchPx - with(density) { gap.toPx() }))
        val lead by eased(spare / 2f, motion.durationTravel, scale)
        // A name may reach into the gaps beside its tile, and a lone result's across the strip's empty width.
        val titleWidth = with(density) { if (results.size == 1) (widthPx - padPx * 2).toDp() else cell + gap }
        // The top screen's card names an empty search and its next step. Alone, this screen does.
        if (results.isEmpty() && alone) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(FindCopy.noMatches, style = emptyStyle.copy(color = theme.onBackground))
                BasicText(session.noMatchStep, style = emptyStyle)
            }
        }
        // Motion belongs to the result list, not its tile. Offscreen results must finish
        // their original pop and keep gliding when a query changes their rank, so entering
        // the viewport never restarts either animation.
        val positions = results.mapIndexed { index, entry ->
            key(entry.id) {
                val at = eased(index.toFloat(), motion.durationTravel, scale)
                val pop = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    if (motion.reduced(scale)) {
                        pop.snapTo(1f)
                        return@LaunchedEffect
                    }
                    delay(min(index, POP_STAGGER_LIMIT) * POP_STAGGER_MS)
                    withContext(SteadyMenu) { pop.animateTo(1f, motion.playful(motion.durationSelect, scale)) }
                }
                ResultPosition(entry, index, at, pop.asState())
            }
        }
        // Follow the animated positions, including tiles crossing the window on a reorder.
        // Prepare the destination window as soon as the cursor moves, before the scroll's
        // next frame makes it visible. Otherwise fast held input can outrun incoming art.
        // Only membership changes recompose; per-frame motion stays in layout and layers.
        val visible by remember(positions, across, targetFirst) {
            derivedStateOf {
                positions.filter {
                    findResultInWindow(it.at.value, shownFirst, across, it.index.toFloat(), targetFirst)
                }
            }
        }
        val resultsToDraw = visible.map { position ->
            key(position.entry.id) {
                val frame = Modifier
                    .offset { IntOffset((padPx + lead + (position.at.value - shownFirst) * pitchPx).roundToInt(), padPx.roundToInt()) }
                    .graphicsLayer {
                        val along = position.at.value - shownFirst
                        val outside = maxOf(-along, along - (across - 1), 0f)
                        val grown = popFrom + (1f - popFrom) * position.pop.value
                        alpha = (1f - outside).coerceIn(0f, 1f) * position.pop.value.coerceIn(0f, 1f)
                        scaleX = grown
                        scaleY = grown
                    }
                Triple(position.entry.id, frame, tile(position.entry, session.onResults && session.index == position.index, cell, titleWidth) { onTap(position.index) })
            }
        }
        resultsToDraw.forEach { (id, frame, draw) -> key(id) { Box(frame) { draw(TileLayer.Face) } } }
        if (results.isNotEmpty()) {
            ResultRing(
                index = focus,
                lit = session.onResults,
                cell = cell,
                left = { padPx + lead + (focus - shownFirst) * pitchPx },
                top = padPx,
                pitchPx = pitchPx,
                scale = scale,
            )
        }
        // Use the same pop/placement frame after the ring; no mirrored notch geometry.
        Box(Modifier.zIndex(1f)) {
            resultsToDraw.forEach { (id, frame, draw) -> key(id) { Box(frame) { draw(TileLayer.Status) } } }
        }
    }
}

private data class ResultPosition(
    val entry: FindEntry,
    val index: Int,
    val at: State<Float>,
    val pop: State<Float>,
)

/**
 * The strip's one ring. It glides from result to result like the grid's, full while the
 * results have the D-pad, and at the theme's rest strength on the best result while the keys do.
 */
@Composable
private fun ResultRing(index: Int, lit: Boolean, cell: Dp, left: () -> Float, top: Float, pitchPx: Float, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val motion = theme.motion
    val strength by eased(if (lit) 1f else theme.style.find.ringRestAlpha, motion.durationFocus, scale)
    val x by eased(index.toFloat(), motion.durationTravel, scale)
    val ring = remember(theme) { FocusRing(theme) }
    val path = remember { Path() }
    val radius = cell * theme.iconRadius
    Box(
        Modifier
            .size(cell)
            .graphicsLayer {
                translationX = left() + (x - index) * pitchPx
                translationY = top
                clip = false
                val grown = 1f + (motion.scaleFocus - 1f) * strength
                scaleX = grown
                scaleY = grown
            }
            .drawBehind {
                val corner = radius.toPx()
                path.reset()
                path.addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(corner, corner)))
                // Only outside the tile, so the glow never washes over the art. The ring fades
                // itself: a faded layer would cut its glow off at the tile's square edge.
                clipPath(path, ClipOp.Difference) { with(ring) { drawFocusRing(corner, alpha = strength) } }
            },
    )
}

/**
 * The top screen's Find: the focused or best result's name and where it lives, the query
 * large in its lit field behind a magnifier, and the filters under it. It sits where the
 * name card does, under the result's art.
 */
@Composable
internal fun FindCard(
    session: FindSession,
    line: FoundLine,
    fieldStyle: TextStyle,
    titleStyle: TextStyle,
    factStyle: TextStyle,
    chipStyle: TextStyle,
    background: Color,
    width: Dp,
    scale: Float,
    modifier: Modifier = Modifier,
    onTapFilter: ((Int) -> Unit)? = null,
) {
    val theme = LocalFoldTheme.current.theme
    val density = LocalDensity.current
    Column(modifier.widthIn(max = width), horizontalAlignment = Alignment.CenterHorizontally) {
        // A card under the name, as Home's name card is, so bright art never washes it out. It
        // stays put while the name in it slides.
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(theme.style.metrics.cardCornerDp.dp))
                .background(background)
                .padding(horizontal = with(density) { CARD_SIDE_PX.toDp() }, vertical = with(density) { CARD_PAD_PX.toDp() }),
        ) {
            // The name slides the way the ring went along the strip.
            SlideSwap(
                target = line,
                scale = scale,
                distance = 32.dp,
                vertical = false,
                direction = { from, to -> to.order.compareTo(from.order) },
                key = { it.key },
            ) { shown ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(
                        text = shown.title ?: FindCopy.noMatches,
                        style = titleStyle.copy(fontWeight = theme.style.type.strongWeight, textAlign = TextAlign.Center),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        text = shown.facts,
                        style = factStyle.copy(textAlign = TextAlign.Center),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        text = shown.playerLabel?.let(PlayerChoiceCopy::opensWith).orEmpty(),
                        style = factStyle.copy(textAlign = TextAlign.Center),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        TypingField(
            typing = session.typing.typing,
            style = fieldStyle,
            background = background,
            scale = scale,
            modifier = Modifier.fillMaxWidth(),
            lead = { Magnifier(theme.muted, with(LocalDensity.current) { fieldStyle.fontSize.toDp() }) },
        )
        Spacer(Modifier.height(12.dp))
        // The filters sit on a pill of the same glass.
        FindFilters(
            session,
            chipStyle,
            scale,
            Modifier
                .fillMaxWidth()
                .clip(theme.style.shape.control())
                .background(background)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            onTapFilter,
        )
    }
}

/** The result the top screen names: its [key], name and facts, and its [order] along the strip. */
internal data class FoundLine(
    val key: String?,
    val title: String?,
    val facts: String,
    val order: Int,
    val playerLabel: String? = null,
)

/** Find's filters, as a [PillCarousel]. A tap on a pill chooses it. */
@Composable
internal fun FindFilters(session: FindSession, style: TextStyle, scale: Float, modifier: Modifier = Modifier, onTap: ((Int) -> Unit)? = null) =
    PillCarousel(session.filters.map { it.label }, session.filter, style, scale, modifier, onTap)

/**
 * A row of pills between L2 and R2's glyphs: Find's filters, or All games' tabs. One highlight
 * glides to the [chosen] pill with the menus' bounce, and the row slides so it stays in view.
 * With [onTap], a tap on a pill chooses it, and a tap on L2's or R2's glyph steps as the
 * trigger would, round the ends, or to them and no further without [wraps]. Without [fills],
 * the row is as wide as its pills, as Play activity's three zooms are.
 */
@Composable
internal fun PillCarousel(
    labels: List<String>,
    chosen: Int,
    style: TextStyle,
    scale: Float,
    modifier: Modifier = Modifier,
    onTap: ((Int) -> Unit)? = null,
    fills: Boolean = true,
    wraps: Boolean = true,
) {
    val theme = LocalFoldTheme.current.theme
    val motion = theme.motion
    val density = LocalDensity.current
    val spans = remember { mutableStateMapOf<Int, Rect>() }
    val glyph = with(density) { style.fontSize.toDp() } * GLYPH_SHARE
    val step = { by: Int ->
        val to = if (wraps) Math.floorMod(chosen + by, labels.size) else (chosen + by).coerceIn(0, labels.lastIndex)
        if (onTap != null && labels.size > 1 && to != chosen) onTap(to)
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PromptImage(promptGlyph(PromptKey.L2), glyph, if (onTap != null) Modifier.hostPress { step(-1) } else Modifier)
        BoxWithConstraints((if (fills) Modifier.weight(1f) else Modifier).clipToBounds()) {
            val room = with(density) { maxWidth.toPx() }
            val end = spans.values.maxOfOrNull { it.right } ?: 0f
            val target = if (!fills) 0f else spans[chosen]?.let { span ->
                // Centred on the chosen pill, as far as the row allows; a short row sits centred.
                if (end <= room) (end - room) / 2f else (span.center.x - room / 2f).coerceIn(0f, end - room)
            } ?: 0f
            // The first time the pills are measured the row snaps to its place; easing there from the left edge
            // showed the tabs slide sideways as the page opened, most of all on a busy cold start.
            val measured = spans[chosen] != null
            var scrollPlaced by remember { mutableStateOf(false) }
            val scroll by motionState(target, motion.arrive(motion.durationTravel, scale), snap = !scrollPlaced)
            LaunchedEffect(measured) {
                if (!measured) return@LaunchedEffect
                withFrameNanos { }
                withFrameNanos { }
                scrollPlaced = true
            }
            val highlight = remember { Animatable(0f) }
            val width = remember { Animatable(0f) }
            // State, so the draw that skipped the highlight before it was placed runs again once it is.
            var placed by remember { mutableStateOf(false) }
            LaunchedEffect(chosen, spans[chosen]) {
                val span = spans[chosen] ?: return@LaunchedEffect
                if (!placed) {
                    highlight.snapTo(span.left)
                    width.snapTo(span.width)
                    placed = true
                    return@LaunchedEffect
                }
                withContext(SteadyMenu) {
                    coroutineScope {
                        launch { highlight.animateTo(span.left, motion.playful(motion.durationSelect, scale)) }
                        launch { width.animateTo(span.width, motion.arrive(motion.durationSelect, scale)) }
                    }
                }
            }
            val ring = remember(theme) { FocusRing(theme) }
            val find = theme.style.find
            val round = theme.style.shape.round
            // Until the chosen pill is measured and lit, the row would draw at its left edge with nothing chosen,
            // and on a cold start that first frame stays up long enough to see it jump; so it waits unseen.
            val waiting = !placed && chosen in labels.indices
            Box(
                (if (fills) Modifier.fillMaxWidth() else Modifier)
                    .graphicsLayer { alpha = if (waiting) 0f else 1f }
                    .fadeEnds(spans, { spans[chosen] }, { scroll }, density),
            ) {
                Row(
                    Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = fills)
                        .graphicsLayer { translationX = -scroll }
                        .drawWithContent {
                            drawContent()
                            if (!placed) return@drawWithContent
                            // Over the pills, so the chosen one is lit glass with the ring's colours at its rim.
                            val corner = size.height * round
                            val topLeft = Offset(highlight.value, 0f)
                            val pill = Size(width.value, size.height)
                            // The rim's stroke sits inside the pill, so the row's edge never cuts half of it off.
                            val rim = find.chosenRimDp.dp.toPx()
                            val inset = Offset(rim / 2f, rim / 2f)
                            val rimSize = Size((pill.width - rim).coerceAtLeast(0f), (pill.height - rim).coerceAtLeast(0f))
                            val rimCorner = (corner - rim / 2f).coerceAtLeast(0f)
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    listOf(ring.start.copy(alpha = find.chosenAlpha), ring.end.copy(alpha = find.chosenAlpha * 0.6f)),
                                    startX = topLeft.x,
                                    endX = topLeft.x + pill.width,
                                ),
                                topLeft = topLeft,
                                size = pill,
                                cornerRadius = CornerRadius(corner, corner),
                            )
                            drawRoundRect(
                                brush = Brush.horizontalGradient(listOf(ring.start, ring.end), startX = topLeft.x, endX = topLeft.x + pill.width),
                                topLeft = topLeft + inset,
                                size = rimSize,
                                cornerRadius = CornerRadius(rimCorner, rimCorner),
                                style = Stroke(rim),
                            )
                        },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val padPx = with(density) { PILL_PAD.toPx() }
                    labels.forEachIndexed { index, label ->
                        val on by eased(if (index == chosen) 1f else 0f, motion.durationFocus, scale)
                        Box(
                            Modifier
                                // A pill the row's edge cuts into peeks in, fading as more of it is cut, so the
                                // row reads as going on past its ends rather than leaving a hole there
                                // (review-C 161). Its padding may pass the edge at full strength.
                                .graphicsLayer {
                                    // The chosen pill always shows; the row centres on it.
                                    if (index == chosen) return@graphicsLayer
                                    val span = spans[index] ?: return@graphicsLayer
                                    val hidden = maxOf(scroll - span.left, span.right - scroll - room, 0f)
                                    val cut = (hidden - padPx).coerceAtLeast(0f)
                                    alpha = 1f - (cut / (span.width * PEEK_SHARE)).coerceIn(0f, 1f)
                                }
                                .then(if (onTap != null) Modifier.hostPress { onTap(index) } else Modifier)
                                .onGloballyPositioned {
                                    val rect = Rect(it.positionInParent(), it.size.toSize())
                                    if (spans[index] != rect) spans[index] = rect
                                }
                                .then(if (fills) Modifier.widthIn(max = this@BoxWithConstraints.maxWidth) else Modifier)
                                .clip(theme.style.shape.control())
                                .drawBehind { drawRoundRect(theme.onBackground.copy(alpha = find.filterAlpha), cornerRadius = CornerRadius(size.height * round)) }
                                .padding(horizontal = PILL_PAD, vertical = 6.dp),
                        ) {
                            BasicText(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = style.copy(color = lerpInk(theme.muted, theme.onBackground, on)),
                            )
                        }
                    }
                }
            }
            // Pills that left the list are forgotten, so the row's end is where its last pill is.
            LaunchedEffect(labels.size) { spans.keys.retainAll { it < labels.size } }
        }
        PromptImage(promptGlyph(PromptKey.R2), glyph, if (onTap != null) Modifier.hostPress { step(1) } else Modifier)
    }
}

/**
 * An edge with more pills past it fades out rather than cutting one in half. Only that edge:
 * scrolled to an end, the end has nothing more and stays plain. Each fade grows in with the
 * [scroll], and shrinks away rather than reach over the [chosen] pill.
 */
private fun Modifier.fadeEnds(
    spans: Map<Int, Rect>,
    chosen: () -> Rect?,
    scroll: () -> Float,
    density: androidx.compose.ui.unit.Density,
): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val width = size.width
        if (width <= 0f) return@drawWithContent
        val end = spans.values.maxOfOrNull { it.right } ?: 0f
        val shift = scroll()
        val fade = with(density) { FADE.dp.toPx() }
        val pill = chosen()
        // How far each fade may reach before it would touch the chosen pill on screen.
        val leftReach = pill?.let { min(fade, max(0f, it.left - shift)) } ?: fade
        val rightReach = pill?.let { min(fade, max(0f, width - (it.right - shift))) } ?: fade
        // How much lies past each edge, up to a fade's width, scaled down as the reach shrinks.
        val left = if (leftReach > 0f) (shift / leftReach).coerceIn(0f, 1f) else 0f
        val right = if (rightReach > 0f) ((end - shift - width) / rightReach).coerceIn(0f, 1f) else 0f
        if (left <= 0f && right <= 0f) return@drawWithContent
        val leftStop = max(leftReach, 1f) / width
        val rightStop = (1f - max(rightReach, 1f) / width).coerceAtLeast(leftStop)
        drawRect(
            brush = Brush.horizontalGradient(
                0f to lerpInk(Color.Black, Color.Transparent, left),
                leftStop to Color.Black,
                rightStop to Color.Black,
                1f to lerpInk(Color.Black, Color.Transparent, right),
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private fun lerpInk(from: Color, to: Color, t: Float): Color = androidx.compose.ui.graphics.lerp(from, to, t.coerceIn(0f, 1f))

/** A magnifying glass (`control.search`), in [ink] at [size], so the field reads as a search before anything is typed. */
@Composable
internal fun Magnifier(ink: Color, size: Dp) {
    val icon = themeIconOrNull("control.search", 128) ?: return
    Image(icon.painter, contentDescription = null, colorFilter = icon.tint(ink), modifier = Modifier.size(size))
}

/**
 * A small eye with a line through it (`badge.hidden`), on a dark disc, in a hidden result's
 * corner. Hidden things still show in Find, so this tells them apart at a glance.
 */
@Composable
internal fun HiddenBadge(size: Dp, modifier: Modifier = Modifier) {
    val theme = LocalFoldTheme.current.theme
    val icon = themeIconOrNull("badge.hidden", 128)
    Box(
        modifier
            .size(size)
            .clip(theme.style.shape.control())
            .background(theme.background.copy(alpha = theme.style.find.hiddenBackingAlpha)),
    ) {
        if (icon != null) Image(icon.painter, contentDescription = null, colorFilter = icon.tint(theme.onBackground), modifier = Modifier.fillMaxSize())
    }
}

/** Find's sliding layer: it rises from the bottom edge as it opens and sinks back as it closes. */
internal fun Modifier.slidingUp(progress: () -> Float): Modifier = graphicsLayer {
    val t = progress()
    alpha = t
    translationY = (1f - t) * size.height * SLIDE_SHARE
}

/** As wide as this, compact Find puts its filters beside the query; the field takes this share. */
private val FIELD_BESIDE_FILTERS = 640.dp
private const val FIELD_SHARE = 0.4f

/** A pill's room either side of its word. */
private val PILL_PAD = 16.dp

/** The share of the keys' screen the result strip takes, at most. */
private const val RESULTS_SHARE = 0.34f

/** At most this many results across, so each stays big enough to read. */
private const val RESULTS_ACROSS = 4.4f
private const val MIN_CELL = 48f

/** Results pop in this far apart, and only the first few wait their turn. */
private const val POP_STAGGER_MS = 28L
private const val POP_STAGGER_LIMIT = 8

/** The L2 and R2 glyphs beside the filters, as a share of their text. */
private const val GLYPH_SHARE = 1.5f

/** A pill cut by the row's edge is gone once this share of its width is past the edge. */
private const val PEEK_SHARE = 0.7f
private const val FADE = 52f

/** The name card's padding, in the top screen's pixels, as Home's name card has. */
private const val CARD_SIDE_PX = 40f
private const val CARD_PAD_PX = 20f

/** How far Find's layer travels up as it opens, as a share of its height. */
private const val SLIDE_SHARE = 0.5f
