package app.foldcade.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What a [GameFileRow] chooses: one version among them, or one DLC on or off. */
internal enum class GameFileKind { Play, Version, Dlc }

/**
 * One of a game's files in Y › Version or Y › DLC. Its name takes up to three lines.
 * The caption says the size and whether
 * the file is on this device or comes down on the next play. A version ends in the ring of a
 * choice, filled on the one that plays; a DLC in a switch. A screen reader hears the whole file
 * name and its state.
 */
@Composable
internal fun GameFileRow(
    label: String,
    caption: String?,
    warning: Boolean,
    description: String,
    kind: GameFileKind,
    on: Boolean,
    focused: Boolean,
    scale: Float,
    labelStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val theme = LocalFoldTheme.current.theme
    val lit = eased(if (focused) 1f else 0f, theme.motion.durationFocus, scale)
    Row(
        modifier
            .semantics(mergeDescendants = true) {
                contentDescription = description
                when (kind) {
                    GameFileKind.Play -> role = Role.Button
                    GameFileKind.Version -> {
                        role = Role.RadioButton
                        selected = on
                    }
                    GameFileKind.Dlc -> {
                        role = Role.Switch
                        toggleableState = ToggleableState(on)
                    }
                }
            }
            .heightIn(min = FILE_ROW_MIN)
            .padding(start = 14.dp, end = 14.dp, top = FILE_ROW_PAD, bottom = FILE_ROW_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(
            Modifier.weight(1f).clearAndSetSemantics {},
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(
                text = label,
                modifier = Modifier.graphicsLayer { alpha = theme.style.menu.labelRestAlpha.let { it + (1f - it) * lit.value } },
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = labelStyle.copy(color = theme.onBackground),
            )
            if (caption != null) {
                BasicText(
                    text = caption,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = labelStyle.copy(color = if (warning) theme.style.colors.attention else theme.muted,
                        fontSize = theme.style.type.hint, fontWeight = theme.style.type.bodyWeight),
                )
            }
        }
        when (kind) {
            GameFileKind.Play -> Unit
            GameFileKind.Version -> CheckMark(on, focused, scale)
            GameFileKind.Dlc -> ToggleSwitch(on, focused, scale)
        }
    }
}

/** As tall as any menu row at the least; a name on two lines and its caption grow it. */
private val FILE_ROW_MIN = 52.dp
private val FILE_ROW_PAD = 10.dp
