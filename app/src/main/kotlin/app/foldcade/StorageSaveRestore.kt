package app.foldcade

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Player
import app.foldcade.language.DialogButton
import app.foldcade.language.homeGameId
import org.json.JSONArray
import org.json.JSONObject

/** Device-owned. A deleted save must return to its original emulator from its original server. */
internal data class StorageRestoreDue(
    val ownerId: String,
    val games: Set<String>,
    val origin: String,
    val playerId: String,
    val slot: String,
    val playerName: String? = null,
) {
    fun matches(route: GameRoute): Boolean = route.storageGameIds().any { it in games }
    fun owns(game: Game): Boolean = homeGameId(game.backendId, game.remoteKey) == ownerId

    fun encode(): String = JSONObject()
        .put("owner", ownerId).put("games", JSONArray(games.toList()))
        .put("origin", origin).put("player", playerId).put("slot", slot).put("playerName", playerName).toString()

    companion object {
        fun forRoute(route: GameRoute, origin: String, player: Player, slot: String, aliases: Set<String> = emptySet()) =
            StorageRestoreDue(homeGameId(route.saves.backendId, route.saves.remoteKey), route.storageGameIds() + aliases,
                origin, player.id, slot, player.displayName)

        fun decode(value: String): StorageRestoreDue = JSONObject(value).let { row ->
            val games = row.getJSONArray("games")
            StorageRestoreDue(row.getString("owner"), (0 until games.length()).map(games::getString).toSet(),
                row.getString("origin"), row.getString("player"), row.getString("slot"),
                row.optString("playerName").takeIf { it.isNotBlank() })
        }
    }
}

/** Only an explicit answer to the missing-head dialog can abandon a restore. */
internal fun SessionStore.answerMissingStorageSave(due: StorageRestoreDue, button: DialogButton): Boolean =
    button == DialogButton.StartWithoutIt && rommOrigin() == due.origin && clearStorageSaveRestore(due)

internal fun GameRoute.storageGameIds(): Set<String> =
    (listOf(play, saves) + servers).mapTo(linkedSetOf(tileId)) { homeGameId(it.backendId, it.remoteKey) }
