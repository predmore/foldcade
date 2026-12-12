// SPDX-License-Identifier: MIT
package app.foldcade.api.plugin

/**
 * What a server save is to its game, so a save manager can say it plainly. Added in API minor 34.
 * A slot's newest version is [Current]; the versions under it are [Older]. Unslotted copies are
 * the library's own [Backup]s, the copies it kept when two saves differed ([KeptAfterConflict]),
 * or anyone else's [Unslotted] save. An unslotted copy with the same content as a version still in a
 * slot is a [Duplicate]: a save manager shows that save once, as its slot version.
 */
enum class ServerSaveKind { Current, Older, Backup, KeptAfterConflict, Unslotted, Duplicate }

/** One listing of a game's server saves and the kind of each, by save ID. Added in API minor 34. */
data class ServerSaveListing(val saves: List<ServerSave>, val kinds: Map<String, ServerSaveKind>)

/**
 * Why a server save delete was refused. [InUse]: it is a slot's newest save, the one a player
 * loads here, or a save another app keeps outside any slot. [ConflictWaiting]: two saves of this
 * game still wait for a choice. Added in API minor 35.
 */
enum class SaveDeleteRefusal { InUse, ConflictWaiting }
