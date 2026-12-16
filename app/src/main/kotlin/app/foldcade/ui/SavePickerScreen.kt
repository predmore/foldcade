package app.foldcade.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.foldcade.FoldcadeApp
import app.foldcade.R
import app.foldcade.RunningApp
import app.foldcade.language.keptSave
import app.foldcade.language.genericSlot
import app.foldcade.language.Copy
import app.foldcade.language.DateStyle
import app.foldcade.language.Effect
import app.foldcade.language.HostScreen
import app.foldcade.language.MARK_CONSOLE
import app.foldcade.language.Meaning
import app.foldcade.language.HintKey
import app.foldcade.language.PromptKey
import app.foldcade.language.SaveDestination
import app.foldcade.language.SaveKind
import app.foldcade.language.SaveProtectionCopy
import app.foldcade.language.SaveStatus
import app.foldcade.language.SavePickerChoice
import app.foldcade.language.SavePickerCopy
import app.foldcade.language.SavePickerSave
import app.foldcade.language.SavePickerState
import app.foldcade.language.SaveSetupCopy
import app.foldcade.language.Theme
import app.foldcade.language.actionFaces
import app.foldcade.language.formatSaveSize
import app.foldcade.language.saveWhen
import app.foldcade.language.attentionLine
import app.foldcade.language.SaveRoute
import app.foldcade.language.SaveRouteAction
import app.foldcade.language.SaveRouteCopy
import app.foldcade.language.SaveRouteMark
import app.foldcade.language.SaveRouteStep
import app.foldcade.language.promptKeyOf
import app.foldcade.language.relativeSaveWhen
import app.foldcade.language.savePickerHints
import app.foldcade.language.saveNames
import app.foldcade.language.datedName
import app.foldcade.language.keptFrom
import app.foldcade.language.cleanupCandidates
import app.foldcade.language.saveNameSaysTime
import app.foldcade.language.destinationName
import app.foldcade.language.destinationDetail

/**
 * The top screen shows what the bottom has focused, large, over the game's own hero art:
 * the focused save's picture, slot, date, maker and size, or, on the status chip and
 * while there is no save to show, the game and how its saves are doing.
 */
@Composable
internal fun SavePickerTop(app: FoldcadeApp, state: SavePickerState, dates: DateStyle, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val art = app.shell.savePickerArt(state.target)
    Box(Modifier.fillMaxSize().background(theme.background)) {
        SceneBackdrop(app, art?.record, art?.query, app.shell.model.motionSpeed, scale)
        Box(Modifier.fillMaxSize().background(design.colors.scrim.copy(alpha = design.saves.backdropDim)))
        val save = state.focused.takeIf { state.cleanup == null }
        val title = eased(if (save != null) 1f else 0f, theme.motion.durationFocus, scale)
        Column(Modifier.fillMaxSize().padding(horizontal = TOP_EDGE_H, vertical = TOP_EDGE_V)) {
            // Over a save, the game's name steps up to the corner; the overview says it large.
            BasicText(
                state.gameLabel,
                modifier = Modifier.graphicsLayer { alpha = title.value },
                style = saveStyle(theme.onBackground, design.type.heroMeta, theme, bold = true),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // A new save rises in from the way the cursor went, as Settings' cards do.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SlideSwap(
                    target = TopSubject(save, if (save == null) 0 else state.index),
                    scale = scale,
                    distance = 28.dp,
                    vertical = true,
                    direction = { from, to -> to.order.compareTo(from.order) },
                    key = { it.save?.id },
                ) { subject ->
                    BoxWithConstraints(Modifier.fillMaxSize().padding(top = 12.dp)) {
                        // The art takes its own shape, up to its share of the width; the words take the rest,
                        // and never less than room to read them whole: on a narrow screen the art gives way.
                        val artMax = topArtMax(maxWidth, design.saves.screenshotShare)
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SAVES_TOP_GAP)) {
                            TopArt(app, art, subject.save?.screenshotUri, Modifier.fillMaxHeight().widthIn(max = artMax))
                            val shown = subject.save
                            if (shown != null) SaveFacts(shown, saveNames(state.saves, state.ownSlots, dates, System.currentTimeMillis(), withTime = true)[shown.id] ?: SavePickerCopy.slot(shown), dates, theme, Modifier.weight(1f),
                                resume = state.showsResumeOnCard, device = state.deviceName, deleting = state.pendingDelete?.id == shown.id)
                            else if (state.cleanup != null) CleanupOverview(state, dates, theme, Modifier.weight(1f))
                            else Overview(state, theme, scale, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** What the top screen is showing, and where it sits in the list, so it can slide the way focus went. */
private data class TopSubject(val save: SavePickerSave?, val order: Int)

/** The save's screenshot, else the game's cover, else its platform's object. Never an empty box. */
@Composable
private fun TopArt(app: FoldcadeApp, art: RunningApp?, screenshot: String?, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val cover = rememberArt(app, art?.record, art?.query)?.cover
    val picture = (screenshot ?: cover)?.let { rememberCoverPainter(app, it, COVER_PX) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (picture != null) {
            Image(
                painter = picture.painter,
                contentDescription = null,
                modifier = Modifier.aspectRatio(picture.ratio, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(theme.style.metrics.cardCornerDp.dp / 2)),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(Modifier.fillMaxHeight(OBJECT_FILL).aspectRatio(1f), contentAlignment = Alignment.Center) {
                MarkIcon(art?.mark ?: MARK_CONSOLE, theme.style.hero.markScale)
            }
        }
    }
}

/**
 * The focused save, large: its name (a slot someone named, else its time), its Playing or Backup
 * chip, then when, where it came from (a Backup's folder), and how big, each led by its symbol.
 */
@Composable
private fun SaveFacts(save: SavePickerSave, name: String, dates: DateStyle, theme: Theme, modifier: Modifier, resume: Boolean = false, device: String? = null,
    deleting: Boolean = false) {
    val design = theme.style
    Column(
        modifier
            // One height for every save, tagged or not, so the card and its date hold still as focus moves.
            .heightIn(min = FACTS_MIN_HEIGHT)
            .clip(RoundedCornerShape(design.metrics.cardCornerDp.dp))
            .background(theme.surface.copy(alpha = design.hero.cardAlpha))
            .padding(CARD_PAD),
        verticalArrangement = Arrangement.spacedBy(design.saves.gapDp.dp),
    ) {
        BasicText(name, style = saveStyle(theme.onBackground, design.type.heroTitle, theme, bold = true, display = true))
        // A save waiting out its delete says so here too, as its row does.
        if (deleting) Tag(SavePickerCopy.deletingTag, design.colors.attention)
        else SavePickerCopy.tag(save)?.let { Tag(it, if (save.playing) theme.focus else theme.muted) }
        // What the save is and why it's here; a save named by its day and time already says when.
        val kind = SavePickerCopy.kindLine(save, device)
        if (kind != null) Fact(if (save.kind == SaveKind.Older) "hourglass" else if (save.kept) "shield" else "saves", kind, theme)
        if (!saveNameSaysTime(name, save.updatedAtMillis, dates)) Fact("clock", saveWhen(save.updatedAtMillis, System.currentTimeMillis(), dates), theme)
        val folder = save.folderLabel
        if (folder != null) Fact("folder", SavePickerCopy.fromFolder(folder), theme)
        else Fact("handheld", SavePickerCopy.sourceDetail(save), theme)
        Fact("cartridge", formatSaveSize(save.sizeBytes), theme)
        // Sync paused after a Storage restore: the card says the way back, led by the head chip's own not-syncing cloud,
        // whichever save is focused.
        if (resume) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(FACT_ICON), contentAlignment = Alignment.Center) {
                val sync = themeIcon("badge.unsynced", R.drawable.ic_badge_unsynced)
                Image(sync.painter, contentDescription = null, colorFilter = sync.tint(design.colors.attention), modifier = Modifier.size(FACT_ICON))
            }
            BasicText(SavePickerCopy.resumeStorageSync, style = saveStyle(design.colors.attention, design.type.heroMeta, theme))
        }
    }
}

/**
 * The Clean up panel's top screen: the rule in words, what it removes now and how much room that frees,
 * what it never touches, and the rule as it stands with its last run.
 */
@Composable
private fun CleanupOverview(state: SavePickerState, dates: DateStyle, theme: Theme, modifier: Modifier) {
    val design = theme.style
    val keep = state.cleanup?.keep ?: return
    val remove = cleanupCandidates(state.saves, keep)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Every line wraps whole: the words are short enough to fit the narrower screen (SaveCleanupTest).
        BasicText(SavePickerCopy.cleanupRule(keep), style = saveStyle(theme.onBackground, design.type.heroTitle, theme, bold = true, display = true)
            .copy(lineBreak = LineBreak.Heading))
        Fact("saves", if (remove.isEmpty()) SavePickerCopy.cleanupNothing
            else SavePickerCopy.cleanupWouldRemove(remove.size, formatSaveSize(remove.sumOf { it.sizeBytes })), theme)
        Fact("shield", SavePickerCopy.cleanupScope, theme)
        Fact("clock", SavePickerCopy.cleanupStatus(state.cleanupKeep, state.cleanupLast, System.currentTimeMillis(), dates, shown = keep), theme)
    }
}

/** The game and its save state, large, with one line under them: how many saves, or why there are none yet. */
@Composable
private fun Overview(state: SavePickerState, theme: Theme, scale: Float, modifier: Modifier) {
    val design = theme.style
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BasicText(
            state.gameLabel,
            style = saveStyle(theme.onBackground, design.type.heroTitle, theme, bold = true, display = true),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        // The badge sits by the first line; a status too long for one wraps under it rather than being cut.
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val (badge, tint) = healthBadge(state.health, theme)
            val icon = themeIcon(badge)
            Image(icon.painter, contentDescription = null, colorFilter = icon.tint(tint), modifier = Modifier.padding(top = 2.dp).size(28.dp))
            BasicText(
                SavePickerCopy.header(state.health),
                // Device-only reads amber even before it earns a tile badge (§10.1).
                style = saveStyle(if (state.health.attentionLine) design.colors.attention else theme.onBackground, design.type.heroMeta, theme, bold = true),
            )
        }
        val route = state.route
        when {
            state.health is SaveStatus.NotSyncing && (state.needsRommSaveChoice || route == null) ->
                BasicText(if (state.canResumeStorageSync) SavePickerCopy.resumeDeviceDetail
                    else SavePickerCopy.explanation(state.health, state.target.playerId == "azahar"),
                style = saveStyle(theme.muted, design.type.dialogBody, theme))
            route != null -> BasicText(route.summary, style = saveStyle(theme.muted, design.type.dialogBody, theme))
        }
        // A game RomM doesn't have: the way there, in the Fix page's marks. The bottom card does the step marked now.
        if (route != null && !state.onRomm && route.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { route.steps.forEach { RouteStep(it, theme) } }
        }
        when {
            !state.onRomm -> Unit
            state.loading -> Pulsing(SavePickerCopy.loading, theme, design.type.heroMeta, scale)
            state.error -> BasicText(if (state.offline) Copy.noInternet else SavePickerCopy.error, style = saveStyle(theme.muted, design.type.heroMeta, theme))
            else -> BasicText(SavePickerCopy.count(state.saves.size), style = saveStyle(theme.muted, design.type.heroMeta, theme))
        }
    }
}

/** One step of the way to RomM: a check once done, a mark on the one to do now, a ring for later, as the Fix page draws them. */
@Composable
private fun RouteStep(step: SaveRouteStep, theme: Theme) {
    val design = theme.style
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            when (step.mark) {
                SaveRouteMark.Done -> {
                    val check = themeIcon("badge.check", R.drawable.ic_badge_check)
                    Image(check.painter, contentDescription = null, colorFilter = check.tint(theme.focus), modifier = Modifier.size(24.dp))
                }
                SaveRouteMark.Now -> BasicText("▸", style = saveStyle(theme.focus, design.type.dialogBody, theme, bold = true))
                SaveRouteMark.Next -> BasicText("○", style = saveStyle(theme.muted, design.type.dialogBody, theme))
            }
        }
        BasicText(step.title, style = saveStyle(if (step.mark == SaveRouteMark.Next) theme.muted else theme.onBackground, design.type.dialogBody, theme,
            bold = step.mark == SaveRouteMark.Now), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A fact led by its symbol. It wraps whole, never cut short: the top screen's words are always given
 * room (see [topArtMax]), in balanced lines so no word is left alone on the last. The symbol stays by the
 * first line, however many lines the words take.
 */
@Composable
private fun Fact(symbol: String, value: String, theme: Theme) {
    val style = saveStyle(theme.onBackground, theme.style.type.heroMeta, theme).copy(lineBreak = LineBreak.Heading)
    val firstLine = with(LocalDensity.current) { style.fontSize.toDp() * FACT_LINE }
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.height(maxOf(firstLine, FACT_ICON)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(FACT_ICON), contentAlignment = Alignment.Center) { SymbolIcon(symbol, 1f, theme.muted) }
        }
        BasicText(value, style = style)
    }
}

/**
 * The bottom screen acts, in Settings' clothes: the header pill with Back and the status chip
 * beside it, then one card of saves under a single gliding highlight. Y opens the slots to copy
 * into in the same card, and a confirmation rises over it as every dialog does.
 */
@Composable
internal fun SavePickerBottom(app: FoldcadeApp, state: SavePickerState, dates: DateStyle, scale: Float, screen: HostScreen, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val model = app.shell.model
    val back = promptKeyOf(model.faceMap.backKey) ?: PromptKey.FaceB
    val art = app.shell.savePickerArt(state.target)
    val press = { meaning: Meaning -> dispatch(app.shell.onMeaning(meaning, screen)) }
        // A delete waiting out its undo window names the save it is about to remove.
        val pendingText = state.pendingDelete?.let { pending ->
            val names = saveNames(state.saves, state.ownSlots, dates, System.currentTimeMillis(), withTime = true)
            SavePickerCopy.deleting(names[pending.id] ?: SavePickerCopy.slot(pending), datedName(pending, state.ownSlots))
        }
        val note = presence(pendingText ?: state.message, theme.motion.durationFocus, scale)
        val hints = savePickerHints(state, model.faceMap)
    Box(Modifier.fillMaxSize().background(theme.background)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = design.saves.edgeDp.dp, vertical = BOTTOM_EDGE_V),
            verticalArrangement = Arrangement.spacedBy(BOTTOM_GAP),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HeaderPill(when { state.copying != null -> SavePickerCopy.copyTo; state.cleanup != null -> SavePickerCopy.cleanUp; else -> SavePickerCopy.title }, back, enabled = !state.busy, scale = scale,
                    count = state.saves.size.takeIf { state.copying == null && state.cleanup == null && !state.loading && !state.error && it > 0 }) { press(Meaning.Back) }
                Spacer(Modifier.weight(1f))
                StatusChip(
                    state.health,
                    // With nothing on RomM yet, the card's Set up saves, or its route's button, holds the focus instead.
                    focused = state.index == 0 && state.statusActs && !state.setupInCard && !state.routeInCard && !state.resumeStorageSyncInCard &&
                        state.copying == null && !state.loading && !state.error && !state.busy,
                    lit = state.confirmation == null,
                    scale = scale,
                ) { dispatch(app.shell.touchSavePickerHeader(state.target)) }
            }
            val incident = (state.health as? SaveStatus.Problem)?.incident
            if (incident != null && !state.loading && !state.error && state.saves.isNotEmpty()) {
                BasicText(SaveProtectionCopy.fixBeforeChoosing(incident),
                    style = saveStyle(design.colors.attention, design.type.dialogBody, theme),
                    modifier = Modifier.hostPress { dispatch(app.shell.touchSavePickerHeader(state.target)) })
            }
            // RomM has the game but its emulator can't sync: the way on, over the list it can't load.
            val route = state.route
            if (state.onRomm && state.pokeCloudSync && !state.loading && incident == null) {
                BasicText("If you’re signed in to PokeDaisy Cloud, it can also change this save. To keep RomM in charge, turn off Settings › Cloud sync › Sync saves in PokeDaisy.",
                    style = saveStyle(theme.muted, design.type.dialogBody, theme))
            }
            val banner = route?.banner
            if (incident == null && banner != null && state.onRomm && !state.loading && !state.error) {
                BasicText(banner,
                    style = saveStyle(design.colors.attention, design.type.dialogBody, theme),
                    modifier = Modifier.hostPress { dispatch(app.shell.touchSavePickerHeader(state.target)) })
            }
            val card = RoundedCornerShape(design.metrics.cardCornerDp.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(card)
                    .background(cardFill(theme, design.settings.cardLift))
                    .border(design.settings.borderDp.dp, theme.onBackground.copy(alpha = design.settings.borderAlpha), card),
            ) {
                val mode = when {
                    state.busy -> CardMode.Busy
                    state.loading -> CardMode.Loading
                    state.error -> CardMode.Error
                    state.copying != null -> CardMode.Destinations
                    state.cleanup != null -> CardMode.Cleanup
                    state.setupInCard -> CardMode.SetUp
                    state.resumeStorageSyncInCard -> CardMode.ResumeSync
                    state.routeInCard -> CardMode.Route
                    state.saves.isEmpty() -> CardMode.Empty
                    else -> CardMode.Saves
                }
                // The save being copied stays named while its slots slide away after the copy.
                var copying by remember { mutableStateOf(state.copying) }
                if (state.copying != null) copying = state.copying
                SlideSwap(
                    target = mode,
                    scale = scale,
                    distance = 40.dp,
                    vertical = false,
                    direction = { from, to -> to.depth.compareTo(from.depth) },
                ) { shown ->
                    when (shown) {
                        CardMode.Loading -> CardNote("cloud", SavePickerCopy.loading, pulse = true, scale = scale)
                        CardMode.Busy -> CardNote(if (state.busyNote != null) "saves" else "cloud", state.busyNote ?: SavePickerCopy.working, pulse = true, scale = scale)
                        // Can't reach RomM wears the not-syncing cloud; no saves yet wears the saves symbol. Neither is a download.
                        // Its way on is a button in the card, as Set up saves is (review-D S-C).
                        CardMode.Error -> CardNote(null, if (state.offline) SavePickerCopy.offline else SavePickerCopy.error, pulse = false, scale = scale,
                            badge = R.drawable.ic_badge_unsynced, modifier = Modifier.hostPress { press(Meaning.Activate) }) {
                            CardButton(app, if (state.offline) SavePickerCopy.wifi else SavePickerCopy.retry, scale) { press(Meaning.Activate) }
                        }
                        CardMode.Empty -> CardNote("saves", SavePickerCopy.empty, pulse = false, scale = scale)
                        CardMode.ResumeSync -> CardNote("saves", if (state.onRomm) SavePickerCopy.empty else SaveRouteCopy.notOnRomm,
                            pulse = false, scale = scale) {
                            CardButton(app, SavePickerCopy.resumeDeviceSave, scale) { dispatch(app.shell.touchSavePickerHeader(state.target)) }
                        }
                        CardMode.SetUp -> SetUpInCard(app, scale) { dispatch(app.shell.touchSavePickerHeader(state.target)) }
                        CardMode.Route -> state.route?.let { route -> RouteInCard(app, route, scale) { dispatch(app.shell.touchSavePickerHeader(state.target)) } }
                        CardMode.Saves -> SaveList(app, state, art, dates, scale, dispatch)
                        CardMode.Destinations -> DestinationList(app, state.copy(copying = state.copying ?: copying), art, dates, scale, dispatch)
                        CardMode.Cleanup -> CleanupPreview(state, dates, scale)
                    }
                }
            }
            Row(
                // A note takes the hints' place at the foot, so it never covers a save.
                Modifier.fillMaxWidth().height(HINT_HEIGHT).graphicsLayer { alpha = 1f - note.progress.value },
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val options = actionFaces(model.faceMap).optionsGlyph
                hints.forEach { hint ->
                    val bottom = actionFaces(model.faceMap).bottomGlyph
                    Row(Modifier.hostPress { press(when (hint.key) { options -> Meaning.Options; bottom -> Meaning.ActivateBottom; PromptKey.Start -> Meaning.Menu; PromptKey.DpadSides -> Meaning.MoveRight; else -> Meaning.Activate }) }) { HintWord(model, hint) }
                }
            }
        }
        // The note sits where the hints were, solid, with its one action beside it: "Deleting your save from
        // Dec 7, 7:00 PM  X Undo". It never covers a row of the list.
        note.shown?.let { text ->
            Box(Modifier.fillMaxSize().padding(horizontal = design.saves.edgeDp.dp, vertical = NOTE_EDGE), contentAlignment = Alignment.BottomCenter) {
                Row(
                    Modifier
                        .rise { note.progress.value }
                        .clip(RoundedCornerShape(design.shape.toastCornerDp.dp))
                        .background(theme.surface)
                        .border(design.settings.borderDp.dp, theme.onBackground.copy(alpha = design.dialog.borderAlpha), RoundedCornerShape(design.shape.toastCornerDp.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    BasicText(text, modifier = Modifier.weight(1f, fill = false),
                        style = saveStyle(theme.onBackground, design.type.dialogBody, theme).copy(textAlign = TextAlign.Center), maxLines = 2)
                    if (pendingText != null) hints.forEach { hint ->
                        Row(Modifier.hostPress { press(Meaning.ActivateBottom) }) { HintWord(model, hint) }
                    }
                }
            }
        }
        val confirm = presence(state.confirmation, theme.motion.durationFocus, scale)
        confirm.shown?.let { choice ->
            val live = state.confirmation == choice
            Confirmation(app, state, choice, dates, Modifier.rise { confirm.progress.value }) { index ->
                if (live) dispatch(app.shell.touchSavePickerConfirm(state.target, choice, index))
            }
        }
    }
}

/** What the card holds. Choosing a slot is a level in, so it slides in from the right and back out. */
private enum class CardMode(val depth: Int) { Loading(0), Busy(0), Error(0), Empty(0), SetUp(0), ResumeSync(0), Route(0), Saves(0), Destinations(1), Cleanup(1) }

/**
 * The cleanup rule's preview, the one place it is set: the number to keep, changed with left and right,
 * over exactly the saves a confirm would remove, each by its name, tag and size.
 */
@Composable
private fun CleanupPreview(state: SavePickerState, dates: DateStyle, scale: Float) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val keep = state.cleanup?.keep ?: return
    val remove = cleanupCandidates(state.saves, keep)
    val names = saveNames(state.saves, state.ownSlots, dates, System.currentTimeMillis(), withTime = true)
    Column(Modifier.fillMaxSize().padding(CARD_INSET).padding(ringReach()), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
        // The choice: "Keep the newest ‹ 5 ›", lit as the focus, as Settings' choice rows are.
        Row(
            Modifier.fillMaxWidth().height(design.saves.rowHeightDp.dp).clip(RoundedCornerShape(design.metrics.cardCornerDp.dp))
                .background(theme.focus.copy(alpha = design.dialog.chipStrongAlpha)).padding(horizontal = ROW_PAD),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(SavePickerCopy.keepNewest, modifier = Modifier.weight(1f), style = saveStyle(theme.onBackground, design.type.menuRow, theme, bold = true), maxLines = 1)
            BasicText("‹  $keep  ›", style = saveStyle(theme.onBackground, design.type.menuRow, theme, bold = true), maxLines = 1)
        }
        // Whether a rule stands, here too, not only on the top screen.
        state.cleanupKeep?.let { on ->
            BasicText(SavePickerCopy.cleanupOnNow(on), modifier = Modifier.padding(horizontal = ROW_PAD),
                style = saveStyle(theme.focus, design.type.hint, theme, bold = true), maxLines = 1)
        }
        SectionLabel(if (remove.isEmpty()) SavePickerCopy.cleanupNothing else SavePickerCopy.cleanupRemoves)
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f).fillMaxWidth().menuFade(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            remove.forEach { save ->
                Row(
                    Modifier.fillMaxWidth().height(design.saves.rowHeightDp.dp).padding(horizontal = ROW_PAD),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BasicText(names[save.id] ?: SavePickerCopy.slot(save), modifier = Modifier.weight(1f),
                        style = saveStyle(theme.muted, design.type.menuRow, theme, bold = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicText(formatSaveSize(save.sizeBytes), style = saveStyle(theme.muted, design.type.hint, theme), maxLines = 1)
                    SavePickerCopy.tag(save)?.let { Tag(it, theme.muted) }
                }
            }
        }
    }
}

/**
 * A game RomM doesn't have: the step to do now, with its button when Foldcade can do it, and what
 * happens to saves already here. With no step to offer, as for a partner's cloud, only what
 * Foldcade knows. The top screen holds the whole checklist.
 */
@Composable
private fun RouteInCard(app: FoldcadeApp, route: SaveRoute, scale: Float, onClick: () -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val now = route.steps.firstOrNull { it.mark == SaveRouteMark.Now }
    if (now == null) {
        CardNote(if (route.steps.isEmpty()) "cloud" else "saves", route.summary, pulse = false, scale = scale)
        return
    }
    Column(
        Modifier.fillMaxSize().padding(CARD_PAD).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(now.title, style = saveStyle(theme.onBackground, design.type.menuRow, theme, bold = true).copy(textAlign = TextAlign.Center))
        now.detail?.let { BasicText(it, style = saveStyle(theme.muted, design.type.dialogBody, theme).copy(textAlign = TextAlign.Center)) }
        when (val action = now.action) {
            is SaveRouteAction.UsePlayer -> CardButton(app, SaveRouteCopy.use(action.choice.label), scale, onClick)
            SaveRouteAction.SetUp -> CardButton(app, Copy.setUp, scale, onClick)
            null -> Unit
        }
        route.note?.let { BasicText(it, style = saveStyle(theme.muted, design.type.hint, theme).copy(textAlign = TextAlign.Center)) }
    }
}

/**
 * Nothing on RomM yet and the emulator still needs setting up: the card's centre is the way on,
 * the not-syncing cloud over Set up saves with A on its cap, ringed as the focus. The top screen
 * already says there are no saves, so the card does not say it again.
 */
@Composable
private fun SetUpInCard(app: FoldcadeApp, scale: Float, onClick: () -> Unit) {
    val design = LocalFoldTheme.current.theme.style
    Column(
        Modifier.fillMaxSize().padding(CARD_PAD),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val cloud = themeIcon("badge.unsynced", R.drawable.ic_badge_unsynced)
        Image(cloud.painter, contentDescription = null, colorFilter = cloud.tint(design.colors.attention), modifier = Modifier.size(NOTE_ART))
        val problem = app.shell.model.savePicker?.health as? SaveStatus.Problem
        if (problem != null) BasicText(SaveProtectionCopy.incidentEmpty, style = saveStyle(LocalFoldTheme.current.theme.muted, design.type.dialogBody, LocalFoldTheme.current.theme))
        CardButton(app, if (problem != null) SaveProtectionCopy.fix else SaveSetupCopy.title, scale, onClick)
    }
}

/** The card's one lit button, which A presses: its glyph, then its word, in the focus ring. */
@Composable
internal fun CardButton(app: FoldcadeApp, label: String, scale: Float, onClick: () -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val model = app.shell.model
    val confirm = promptKeyOf(model.faceMap.confirmKey) ?: PromptKey.FaceA
    val pop = bouncy(1f, scale)
    val focusRing = remember(theme) { FocusRing(theme) }
    Row(
        Modifier
            .graphicsLayer {
                val grow = 1f + design.menu.artGrow / 3f * pop.value
                scaleX = grow
                scaleY = grow
            }
            .drawBehind {
                val corner = size.height / 2f * design.shape.round
                drawRoundRect(color = theme.surface, cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner))
                with(focusRing) { drawFocusRing(corner, alpha = 1f) }
            }
            .hostPress(onClick)
            .padding(start = 14.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PromptImage(if (confirm in model.held) "${promptGlyph(confirm)}_filled" else promptGlyph(confirm), 32.dp)
        BasicText(label, style = saveStyle(theme.onBackground, design.type.menuRow, theme, bold = true), maxLines = 1)
    }
}

@Composable
private fun SaveList(app: FoldcadeApp, state: SavePickerState, art: RunningApp?, dates: DateStyle, scale: Float, dispatch: (Effect?) -> Unit) {
    val slots = rememberSelectionSlots()
    val scroll = rememberScrollState()
    val now = System.currentTimeMillis()
    val focus = (state.index - 1).takeIf { it >= 0 }
    val names = saveNames(state.saves, state.ownSlots, dates, now, withTime = true)
    // Pictures only when RomM holds a screenshot: otherwise every row wore the same console mark.
    val thumbs = state.saves.any { it.screenshotUri != null }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .wholeRows(state.saves.size)
            // The group labels break the list's whole-row pitch, so a row the card's edge cuts fades out rather than showing sliced.
            .menuFade(scroll, fade = LocalFoldTheme.current.theme.style.saves.rowHeightDp.dp * 0.6f)
            // The card's inset sits outside the scroll and only the ring's room inside it, so a
            // row beyond either end shows less than its own empty margin, a thumbnail's included.
            .padding(CARD_INSET)
            .verticalScroll(scroll)
            .padding(ringReach())
            .selectionHighlight(slots, focus, ring = state.confirmation == null, scale = scale),
        verticalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        val keptFrom = keptFrom(state.saves)
        state.saves.forEachIndexed { index, save ->
            val focused = focus == index
            if (index == 0 && keptFrom != null) SectionLabel(SavePickerCopy.inUseSection, top = false)
            if (index == keptFrom) SectionLabel(SavePickerCopy.keptSection)
            SaveRow(
                app, save, names[save.id] ?: SavePickerCopy.slot(save), relativeSaveWhen(save.updatedAtMillis, now, dates), dates, art.takeIf { thumbs }, thumbs, focused, scale,
                Modifier.selectionSlot(slots, index).keepInView(focused).hostPress { dispatch(app.shell.touchSavePickerSave(state.target, save.id)) },
                deleting = state.pendingDelete?.id == save.id,
            )
        }
    }
    // The list holds whole rows, so nothing peeks past the card's foot: a quiet mark says more saves wait below.
    val theme = LocalFoldTheme.current.theme
    val more = eased(if (scroll.value < scroll.maxValue) 1f else 0f, theme.motion.durationFocus, scale)
    BasicText(
        "▾",
        modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = more.value },
        style = saveStyle(theme.onBackground.copy(alpha = theme.style.menu.labelRestAlpha), theme.style.type.heroMeta, theme, bold = true),
    )
    }
}

@Composable
private fun DestinationList(app: FoldcadeApp, state: SavePickerState, art: RunningApp?, dates: DateStyle, scale: Float, dispatch: (Effect?) -> Unit) {
    val destinations = state.destinations()
    val names = saveNames(state.saves, state.ownSlots, dates, System.currentTimeMillis(), withTime = true)
    if (destinations.isEmpty()) {
        CardNote("folder", SavePickerCopy.noDestinations, pulse = false, scale = scale)
        return
    }
    val slots = rememberSelectionSlots()
    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .wholeRows(destinations.size)
            .menuFade(scroll)
            // The card's inset sits outside the scroll and only the ring's room inside it, so a
            // row beyond either end shows less than its own empty margin, a thumbnail's included.
            .padding(CARD_INSET)
            .verticalScroll(scroll)
            .padding(ringReach())
            .selectionHighlight(slots, state.destinationIndex, ring = state.confirmation == null, scale = scale),
        verticalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        destinations.forEachIndexed { index, destination ->
            val focused = state.destinationIndex == index
            DestinationRow(
                destination, destinationDetail(destination, state.saves, names, state.ownSlots), focused, scale,
                Modifier.selectionSlot(slots, index).keepInView(focused).hostPress { dispatch(app.shell.touchSavePickerDestination(state.target, destination)) },
            )
        }
    }
}

/**
 * One save at the menus' one row height: its picture, its slot, where it came from when that
 * is not this device, how long ago, and Playing on the one Foldcade plays. A Backup rests quieter.
 */
@Composable
private fun SaveRow(app: FoldcadeApp, save: SavePickerSave, name: String, whenText: String, dates: DateStyle, art: RunningApp?, thumb: Boolean, focused: Boolean, scale: Float, modifier: Modifier,
    deleting: Boolean = false) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val lit = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    val lift = bouncy(if (focused) 1f else 0f, scale)
    val rest = if (save.kept) design.saves.backupAlpha else design.menu.labelRestAlpha
    Row(
        modifier.fillMaxWidth().height(design.saves.rowHeightDp.dp).padding(horizontal = ROW_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (thumb) Thumb(app, save.screenshotUri, if (save.kept) "shield" else art?.mark, lit, lift, rest)
        BasicText(
            name,
            modifier = Modifier.weight(1f).graphicsLayer { alpha = rest + (1f - rest) * lit.value },
            // A kept copy's name rests in the muted ink, so the saves in use read first even once the label scrolls away.
            style = saveStyle(if (save.kept && !focused) theme.muted else theme.onBackground, design.type.menuRow, theme, bold = true),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = Modifier.graphicsLayer { alpha = if (save.kept) rest + (1f - rest) * lit.value else 1f }
        if (save.origin?.thisDevice != true || save.folderLabel != null) {
            Row(meta.widthIn(max = SOURCE_MAX), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(MARK_SIZE), contentAlignment = Alignment.Center) { SymbolIcon(if (save.folderLabel != null) "folder" else "handheld", 1f, theme.muted) }
                BasicText(SavePickerCopy.source(save), style = saveStyle(theme.muted, design.type.hint, theme), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // A save named by its day and time already says when.
        if (!name.startsWith(whenText) && !saveNameSaysTime(name, save.updatedAtMillis, dates)) BasicText(whenText, modifier = meta, style = saveStyle(theme.muted, design.type.hint, theme), maxLines = 1, softWrap = false)
        if (deleting) Tag(SavePickerCopy.deletingTag, theme.style.colors.attention)
        else SavePickerCopy.tag(save)?.let { Tag(it, if (save.playing) theme.focus else theme.muted) }
    }
}

/** A quiet, unfocusable label over the page's kept copies, so the saves in use read apart from them. */
@Composable
private fun SectionLabel(text: String, top: Boolean = true) {
    val theme = LocalFoldTheme.current.theme
    BasicText(
        text,
        modifier = Modifier.fillMaxWidth().padding(start = ROW_PAD, end = ROW_PAD, top = if (top) SECTION_GAP else 0.dp, bottom = SECTION_GAP),
        style = saveStyle(theme.muted, theme.style.type.hint, theme, bold = true),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A slot to copy into: whose it is, then what it holds now. */
@Composable
private fun DestinationRow(destination: SaveDestination, name: String, focused: Boolean, scale: Float, modifier: Modifier) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val lit = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    val rest = design.menu.labelRestAlpha
    Row(
        modifier.fillMaxWidth().height(design.saves.rowHeightDp.dp).padding(horizontal = ROW_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(MARK_SIZE * 1.6f), contentAlignment = Alignment.Center) { SymbolIcon("handheld", 1f, theme.muted) }
        BasicText(
            destination.source,
            modifier = Modifier.weight(1f).graphicsLayer { alpha = rest + (1f - rest) * lit.value },
            style = saveStyle(theme.onBackground, design.type.menuRow, theme, bold = true),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(name, modifier = Modifier.widthIn(max = SOURCE_MAX * 2.5f), style = saveStyle(theme.muted, design.type.hint, theme),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row's picture on a soft square: the save's screenshot, else [symbol] in one ink, as Settings' tiles wear theirs. */
@Composable
private fun Thumb(app: FoldcadeApp?, screenshot: String?, symbol: String?, lit: androidx.compose.runtime.State<Float>, lift: androidx.compose.runtime.State<Float>, rest: Float) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val shot = if (app != null && screenshot != null) rememberCoverPainter(app, screenshot, THUMB_PX) else null
    Box(
        Modifier
            .size(THUMB)
            .lifted(lit, lift, grow = design.menu.artGrow, rest = rest)
            .clip(RoundedCornerShape(design.shape.thumbCornerDp.dp / 2))
            .background(theme.onBackground.copy(alpha = design.menu.quickTileAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        if (shot != null) {
            Image(shot.painter, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            val mark = symbol?.takeIf { symbolIcon(it) != null } ?: MARK_CONSOLE
            SymbolIcon(mark, SYMBOL_FILL, theme.onBackground)
        }
    }
}

/** The card's one line when there is no list: a symbol over a few words, the symbol breathing while it waits. */
@Composable
internal fun CardNote(
    symbol: String?,
    text: String,
    pulse: Boolean,
    scale: Float,
    modifier: Modifier = Modifier,
    badge: Int? = null,
    /** A long wait: the mark breathes deep, in the focus colour, as a busy tile's does. */
    busy: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val theme = LocalFoldTheme.current.theme
    val breath = if (pulse && !(busy && theme.motion.reduced(scale))) {
        val transition = rememberInfiniteTransition()
        transition.animateFloat(if (busy) BUSY_BREATH_LOW else theme.style.menu.labelRestAlpha, 1f, theme.motion.pulse(scale))
    } else null
    Column(
        modifier.fillMaxSize().padding(CARD_PAD),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(NOTE_ART).graphicsLayer { alpha = breath?.value ?: theme.style.menu.artRestAlpha }, contentAlignment = Alignment.Center) {
            if (badge != null) {
                val art = themeIcon(badge)
                Image(art.painter, contentDescription = null, colorFilter = art.tint(theme.style.colors.attention), modifier = Modifier.fillMaxSize())
            } else if (symbol != null) SymbolIcon(symbol, 1f, if (busy) theme.focus else theme.onBackground)
        }
        BasicText(text, style = saveStyle(theme.onBackground, theme.style.type.menuRow, theme).copy(textAlign = TextAlign.Center))
        action?.invoke()
    }
}

/** The page's name with the Back glyph, as Settings and Play activity wear it. A tap goes back. */
@Composable
private fun HeaderPill(title: String, back: PromptKey, enabled: Boolean, scale: Float, count: Int? = null, onBack: () -> Unit) {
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
        SlideSwap(target = title, scale = scale, distance = 16.dp, vertical = true, direction = { _, to -> if (to == SavePickerCopy.title) -1 else 1 }) { shown ->
            BasicText(shown, style = saveStyle(theme.onBackground, theme.style.type.heroTitle, theme, bold = true, display = true), maxLines = 1)
        }
        // How many saves the list holds, so a list longer than the card says so before it scrolls.
        if (count != null) BasicText(count.toString(), style = saveStyle(theme.muted, theme.style.type.heroTitle, theme, display = true), maxLines = 1)
    }
}

/**
 * How this game's saves are doing, in a chip at the page's head. It is only read while all is well;
 * while setup or an upload is waiting it is the first thing focused, and wears the ring A acts on.
 */
@Composable
private fun StatusChip(health: SaveStatus, focused: Boolean, lit: Boolean, scale: Float, onClick: () -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val design = theme.style
    val ring = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    val ringLit = eased(if (lit) 1f else 0f, theme.motion.durationFocus, scale)
    val pop = bouncy(if (focused) 1f else 0f, scale)
    val focusRing = remember(theme) { FocusRing(theme) }
    val attention = health.attentionLine
    val (badge, tint) = healthBadge(health, theme)
    Row(
        Modifier
            .graphicsLayer {
                val grow = 1f + design.menu.artGrow / 3f * pop.value
                scaleX = grow
                scaleY = grow
            }
            .drawBehind {
                val corner = size.height / 2f * design.shape.round
                drawRoundRect(
                    color = if (attention) design.colors.attention.copy(alpha = design.dialog.chipStrongAlpha) else theme.surface,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
                )
                val shown = ring.value * ringLit.value
                if (shown > 0f) with(focusRing) { drawFocusRing(corner, alpha = shown) }
            }
            .hostPress(onClick)
            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val icon = themeIcon(badge)
        Image(icon.painter, contentDescription = null, colorFilter = icon.tint(tint), modifier = Modifier.size(22.dp))
        BasicText(
            SavePickerCopy.header(health),
            style = saveStyle(if (attention) design.colors.attention else theme.onBackground, design.type.hint, theme, bold = true),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The sync badge in focus while saves reach RomM, the unsynced cloud in amber while they can't. */
private fun healthBadge(health: SaveStatus, theme: Theme): Pair<Int, Color> = when (health) {
    is SaveStatus.Protected -> R.drawable.ic_badge_check to theme.focus
    is SaveStatus.Problem, is SaveStatus.NotSyncing, is SaveStatus.Waiting, is SaveStatus.DeviceOnly -> R.drawable.ic_badge_unsynced to theme.style.colors.attention
    else -> R.drawable.ic_badge_cloud to theme.muted
}

/**
 * Play, copy or set up, asked once in the dialog every other question uses. Play and copy open
 * on Cancel; Set up, which loses nothing, opens on itself. B is Cancel and says so.
 */
@Composable
private fun Confirmation(app: FoldcadeApp, state: SavePickerState, choice: SavePickerChoice, dates: DateStyle, modifier: Modifier, onButton: (Int) -> Unit) {
    val copyTo = (choice as? SavePickerChoice.Copy)?.destination
    val names = saveNames(state.saves, state.ownSlots, dates, System.currentTimeMillis(), withTime = true)
    val destination = copyTo?.let { destinationName(it, state.saves, names, state.ownSlots) }.orEmpty()
    // The save a copy or a delete acts on, by its name on the page.
    val acted = (choice as? SavePickerChoice.Copy)?.save ?: (choice as? SavePickerChoice.Delete)?.save
    val copied = acted?.let { names[it.id] }
    // A slot named by its day is named by whose it is; the day is the save there now, which is kept.
    val generic = copyTo != null && genericSlot(copyTo.slot, state.ownSlots)
    val current = copyTo?.let { keptSave(it, state.saves, destination, state.ownSlots) }
    val action = when (choice) {
        is SavePickerChoice.Play -> SavePickerCopy.play
        // A copy over a slot's save is a replace, as the title says.
        is SavePickerChoice.Copy -> if (current != null) SavePickerCopy.replace else SavePickerCopy.copy
        SavePickerChoice.Setup -> Copy.setUp
        SavePickerChoice.ResumeStorageSync -> SavePickerCopy.resumeDeviceSave
        is SavePickerChoice.UsePlayer -> SaveRouteCopy.use(choice.choice.label)
        is SavePickerChoice.Delete -> SavePickerCopy.delete
        is SavePickerChoice.Cleanup -> when {
            choice.remove.isEmpty() -> if (choice.changes) SavePickerCopy.change else SavePickerCopy.turnOn
            choice.turnsOn -> SavePickerCopy.removeAndTurnOn
            choice.changes -> SavePickerCopy.removeAndChange
            else -> SavePickerCopy.remove
        }
    }
    DialogFrame(
        app = app,
        title = SavePickerCopy.confirmationTitle(choice, state.playerName, destination, generic, replaces = current != null),
        body = SavePickerCopy.confirmationBody(choice, state.target.playerId, state.playerName, dates, state.restartsOpenGame, state.ownSlots, current,
            state.deviceName, restoresSync = state.needsRommSaveChoice, copied = copied,
            copiedDated = acted?.let { datedName(it, state.ownSlots) } == true),
        buttons = listOf(action, SavePickerCopy.cancel),
        focused = state.confirmIndex,
        // B is Cancel, which wears Back's key.
        hints = emptyList(),
        backButton = 1,
        modifier = modifier,
        onButton = onButton,
    )
}

/** A small word in its own colour on a soft pill of it: Playing, or Backup. */
@Composable
private fun Tag(label: String, color: Color) {
    val theme = LocalFoldTheme.current.theme
    BasicText(
        label,
        Modifier.clip(theme.style.shape.control()).background(color.copy(alpha = theme.style.dialog.chipStrongAlpha)).padding(horizontal = 10.dp, vertical = 2.dp),
        maxLines = 1,
        style = saveStyle(color, theme.style.type.hint, theme, bold = true),
    )
}

@Composable
private fun Pulsing(text: String, theme: Theme, size: TextUnit, scale: Float) {
    val transition = rememberInfiniteTransition()
    val pulse by transition.animateFloat(theme.style.menu.labelRestAlpha, 1f, theme.motion.pulse(scale))
    BasicText(text, modifier = Modifier.graphicsLayer { alpha = pulse }, style = saveStyle(theme.muted, size, theme))
}

private fun saveStyle(color: Color, size: TextUnit, theme: Theme, bold: Boolean = false, display: Boolean = false): TextStyle = TextStyle(
    color = color,
    fontSize = size,
    fontFamily = if (display) theme.displayFont else theme.font,
    fontWeight = if (bold) theme.style.type.strongWeight else theme.style.type.bodyWeight,
)

/**
 * The bottom screen is about 538 × 468dp. Its margins, header, and hints leave the card
 * about 330dp, five rows and a half, so a sixth save shows there is more.
 */
private val BOTTOM_EDGE_V = 16.dp
private val BOTTOM_GAP = 12.dp
private val HINT_HEIGHT = 28.dp
private val ROW_GAP = 4.dp
private val SECTION_GAP = 8.dp
/** The foot note's distance from the screen's bottom edge: it sits on the hints' row. */
private val NOTE_EDGE = 8.dp
private val ROW_PAD = 12.dp
private val CARD_INSET = 4.dp
private val CARD_PAD = 24.dp
private val THUMB = 36.dp

/**
 * A save list's height in whole rows, when it holds more than fit: the card's edge then never
 * cuts a row in half, and the rows sit centred in the card. A list that fits fills the card.
 * Only the ring's room is inside the scroll, so the first and last rows' rings are never
 * clipped, and the card's inset is outside it. At either end of the scroll, what shows of the
 * next row is then less than its own empty margin above or below its words or thumbnail.
 */
@Composable
private fun Modifier.wholeRows(rows: Int): Modifier {
    val pad = ringReach() + CARD_INSET
    val row = LocalFoldTheme.current.theme.style.saves.rowHeightDp.dp
    return layout { measurable, constraints ->
        val pitch = (row + ROW_GAP).roundToPx()
        val fits = ((constraints.maxHeight - (pad * 2).roundToPx() + ROW_GAP.roundToPx()) / pitch).coerceAtLeast(1)
        val height = if (rows <= fits || !constraints.hasBoundedHeight) constraints.maxHeight
            else (fits * pitch - ROW_GAP.roundToPx() + (pad * 2).roundToPx()).coerceAtMost(constraints.maxHeight)
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, (constraints.maxHeight - height) / 2) }
    }
}
private const val THUMB_PX = 144
private val MARK_SIZE = 14.dp
private val SOURCE_MAX = 120.dp
private val NOTE_ART = 56.dp
private const val SYMBOL_FILL = 0.72f

/**
 * The hero screen keeps Play activity's margins. It is about 960 × 540dp on the Thor's top screen,
 * but the hero can sit on the 620 × 540dp lower one too.
 */
private val TOP_EDGE_H = 40.dp
private val TOP_EDGE_V = 24.dp
internal val SAVES_TOP_GAP = 32.dp
/**
 * The least width the hero screen's words get beside the art: a save's card, or the cleanup rule,
 * reads in whole lines there. On the lower screen the art narrows to leave it; on the top one the
 * art's own share already does.
 */
internal val SAVES_TOP_TEXT_MIN = 300.dp
/** A fact's first line, in ems of its type: Nunito's own line height, so the symbol centres on it. */
private const val FACT_LINE = 1.364f

/** How wide the hero screen's art may be in a row [width] wide: its [share], less whatever the words need. */
internal fun topArtMax(width: Dp, share: Float): Dp = minOf(width * share, width - SAVES_TOP_GAP - SAVES_TOP_TEXT_MIN).coerceAtLeast(0.dp)
private val FACT_ICON = 24.dp
/** Room for a save's name, its tag, a two-line kind line, where it came from and its size. */
private val FACTS_MIN_HEIGHT = 300.dp
private const val COVER_PX = 1024
private const val OBJECT_FILL = 0.8f

/** How far a busy mark breathes down, as a downloading tile's cloud does. */
private const val BUSY_BREATH_LOW = 0.35f
