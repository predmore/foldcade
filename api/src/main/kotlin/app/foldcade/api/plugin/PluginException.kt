// SPDX-License-Identifier: MIT

package app.foldcade.api.plugin

/**
 * A failure from a plugin call that the shell can show.
 *
 * Implementations rethrow [kotlin.coroutines.cancellation.CancellationException].
 * They must not catch it, and they must not wrap it in [PluginException].
 * Cancellation is not one of these failures.
 * Open. A plugin that branches on this must use an `else` branch.
 */
sealed class PluginException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class NotAuthenticated(
        message: String,
        cause: Throwable? = null,
    ) : PluginException(message, cause)

    /** A save choice was definitively refused; its commit did not change server or player bytes. */
    class SaveChoiceRefused(message: String, cause: Throwable? = null) : PluginException(message, cause)

    /** A delete was refused before anything was deleted, for [why]. Added in API minor 35. */
    class SaveDeleteRefused(val why: SaveDeleteRefusal, message: String = "The save can't be deleted: $why") : PluginException(message)

    /**
     * A delete stopped after the server may already have removed some of what it was asked to.
     * The player should look at the saves again before trying once more. Added in API minor 35.
     */
    class SaveDeleteIncomplete(message: String, cause: Throwable? = null) : PluginException(message, cause)

    /** Downloaded save bytes cannot be placed in the selected player's slot; nothing was promoted. */
    class SaveFormatMismatch : PluginException("Save format does not fit the player")

    /** The plugin cannot reach its source. Offline is this failure. */
    class Unavailable(
        message: String,
        cause: Throwable? = null,
    ) : PluginException(message, cause)

    /**
     * The server speaks a protocol this plugin does not.
     * [serverVersion] is the version the server reported.
     */
    class ProtocolMismatch(
        val serverVersion: String,
        message: String,
        cause: Throwable? = null,
    ) : PluginException(message, cause)

    class NotFound(
        message: String,
        cause: Throwable? = null,
    ) : PluginException(message, cause)
}
