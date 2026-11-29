package app.foldcade.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.foldcade.FoldcadeApp
import app.foldcade.language.Effect
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.StorageCopy
import app.foldcade.language.StoragePage
import app.foldcade.language.StorageTab
import app.foldcade.language.StorageVolume
import app.foldcade.language.storageBasket
import app.foldcade.language.storageHints
import app.foldcade.language.storageSegments

@Composable
internal fun StorageTop(page: StoragePage, holding: Boolean, progress: Float) {
    val theme = LocalFoldTheme.current.theme
    Column(Modifier.fillMaxSize().background(theme.background.copy(alpha = 1f)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val item = page.focused
        val basket = storageBasket(page, holding)
        if (holding && basket.items.isNotEmpty()) {
            StorageLabel(basket.title + " · " + (progress * 100).toInt() + "%")
            basket.shown.forEach { StorageLabel("${it.name} · ${it.sizeLabel}") }
            if (basket.more > 0) StorageLabel(StorageCopy.more(basket.more))
            basket.costs.forEach { StorageLabel(it.second) }
        } else if (item != null) {
            StorageLabel(item.name)
            StorageLabel(item.sizeLabel)
            item.costLine?.let { StorageLabel(it) }
        } else page.capacity[StorageVolume.Internal]?.let {
            StorageLabel(StorageCopy.free(it.freeBytes))
            StorageLabel(StorageCopy.overview(it.totalBytes))
        }
        if (!holding && basket.items.isNotEmpty()) StorageLabel(basket.summary)
        storageSegments(page, holding).forEach { StorageLabel(it.label) }
    }
}

@Composable
internal fun StorageBottom(app: FoldcadeApp, page: StoragePage, single: Boolean, screen: HostScreen, dispatch: (Effect?) -> Unit) {
    val theme = LocalFoldTheme.current.theme
    val shell = app.shell
    val state = rememberLazyListState()
    LaunchedEffect(page.focus, page.rows) {
        val index = page.rows.indexOfFirst { it.id == page.focus }
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
    }
    Column(Modifier.fillMaxSize().background(theme.background.copy(alpha = 1f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val free = page.capacity[StorageVolume.Internal]?.freeBytes?.let(StorageCopy::free)
        StorageLabel(if (single && free != null) "${StorageCopy.title} · $free" else StorageCopy.title,
            Modifier.clickable { dispatch(shell.touchStorage(Meaning.Back, screen)) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StorageTab.entries.forEach { tab ->
                StorageLabel(tab.label, Modifier.clickable { shell.touchStorageTab(tab) }.padding(4.dp))
            }
        }
        if (single) storageSegments(page).forEach { StorageLabel(it.label) }
        if (page.tab == StorageTab.Apps && page.usageAccessMissing) {
            StorageLabel(StorageCopy.usage)
            StorageLabel(StorageCopy.allow, Modifier.clickable { dispatch(shell.touchStorage(Meaning.Activate, screen)) })
        } else if (page.rows.isEmpty()) {
            StorageLabel(if (page.measuring) StorageCopy.measuring else StorageCopy.empty(page.tab))
        }
        LazyColumn(Modifier.weight(1f), state = state) {
            items(page.rows, key = { it.id }) { item ->
                val mark = when {
                    item.id in page.checked -> "✓ "
                    item.deletable -> "○ "
                    item.lockedReason != null -> "🔒 "
                    else -> ""
                }
                val color = if (page.focus == item.id) theme.onBackground.copy(alpha = .15f) else theme.background
                Column(Modifier.fillMaxWidth().background(color).clickable { dispatch(shell.touchStorageItem(item.id, screen)) }.padding(7.dp)) {
                    StorageLabel("$mark${item.name} · ${item.sizeLabel}")
                    StorageLabel(item.subline().joinToString(" · "))
                }
            }
        }
        page.message?.let { StorageLabel(it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (hint in storageHints(page, shell.model.faceMap)) {
                val modifier = when {
                    hint.label.startsWith(StorageCopy.hold(0, 0)) -> Modifier.pointerInput(screen) {
                        detectTapGestures(onPress = {
                            dispatch(shell.touchStorageDelete(true, screen))
                            try { dispatch(shell.touchStorageDelete(false, screen, canceled = !tryAwaitRelease())) }
                            finally { shell.cancelDeleteHold(shell.inputWindow(screen)) }
                        })
                    }
                    hint.label == StorageCopy.checkAll || hint.label == StorageCopy.clearChecks ->
                        Modifier.clickable { dispatch(shell.touchStorage(Meaning.Options, screen)) }
                    else -> Modifier
                }
                StorageLabel(hint.label, modifier)
            }
        }
    }
}

@Composable
private fun StorageLabel(text: String, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = TextStyle(color = LocalFoldTheme.current.theme.onBackground, fontSize = LocalFoldTheme.current.theme.style.type.menuRow))
}
