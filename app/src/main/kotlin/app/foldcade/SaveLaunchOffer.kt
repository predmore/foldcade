package app.foldcade

import app.foldcade.api.plugin.HostedSaveFolder
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.language.DialogButton
import app.foldcade.language.SettingFix
import app.foldcade.language.SettingFixes
import app.foldcade.plugins.recomp.PeanutsRecompPlayer

/** The opt-out applies to every adapter; LaunchSaves still prepares firmware separately. */
internal fun saveSyncForLaunch(player: Player, declinedFor: String?): Boolean = declinedFor != player.id

/** Only an unresolved save spot offers a retry without syncing; failed writes must stop. */
internal fun unresolvedSaveHold(failure: SaveNotPlaced, pending: () -> PendingBackendLaunch): PendingBackendLaunch? =
    if (failure is UnresolvedSaveNotPlaced) pending() else null

/** Back and Not now cancel. Only the explicit opt-out retries the held launch. */
internal fun answerUnresolvedSaveHold(
    button: DialogButton,
    cancel: () -> Unit,
    openPlayer: () -> Unit,
    playWithoutSyncing: () -> Unit,
) {
    if (button == DialogButton.PlayWithoutSyncing) {
        playWithoutSyncing()
    } else {
        cancel()
        if (button == DialogButton.SetUpSaves) openPlayer()
    }
}

/** A choice for this launch only. The caller passes the declining player's id on its retry. */
internal sealed interface SaveLaunchOffer {
    data object Folder : SaveLaunchOffer
    data class Setup(val steps: String) : SaveLaunchOffer
}

internal enum class SaveFolderAnswer { Chosen, PlayWithoutSyncing, PickerCancelled }

internal sealed interface SaveLaunchContinuation {
    data class Launch(val declinedFor: String?) : SaveLaunchContinuation
    data object Cancel : SaveLaunchContinuation
}

/** A picked folder still lets the hosted/card setup ask run; both decline paths bypass only this player. */
internal fun saveLaunchContinuation(playerId: String, answer: SaveFolderAnswer, needsFolderToStart: Boolean): SaveLaunchContinuation = when {
    answer == SaveFolderAnswer.Chosen -> SaveLaunchContinuation.Launch(null)
    needsFolderToStart -> SaveLaunchContinuation.Cancel
    else -> SaveLaunchContinuation.Launch(playerId)
}

internal fun saveLaunchOffer(
    player: Player,
    onServer: Boolean,
    declinedFor: String? = null,
    sync: SaveSyncState? = null,
    asked: SettingFix? = null,
): SaveLaunchOffer? = when {
    player is app.foldcade.plugins.hokkaido.HokkaidoPlayer -> null
    !onServer || declinedFor == player.id || player is PeanutsRecompPlayer -> null
    player is HostedSaveFolder && player.hostedSetup?.hostedFolderInUse() == false -> SaveLaunchOffer.Setup(player.hostedFolderSteps).unlessAsked(asked)
    player is SaveFolderHolder && player !is HostedSaveFolder && !player.hasSaveFolder() -> SaveLaunchOffer.Folder
    sync is SaveSyncState.NeedsSetup -> SaveLaunchOffer.Setup(sync.steps).unlessAsked(asked)
    else -> null
}

private fun SaveLaunchOffer.Setup.unlessAsked(asked: SettingFix?) =
    takeUnless { asked != null && SettingFixes.forCause(steps) == asked }
