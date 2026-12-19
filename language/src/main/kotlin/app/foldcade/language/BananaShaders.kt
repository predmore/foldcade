package app.foldcade.language

/**
 * Banana Native, the engine inside Hokkaido, builds a Switch 2 game's shaders the first time the game asks for each,
 * and a scene can stay black until they are ready. Its own launcher can build the whole set ahead of time. Foldcade
 * learns which games still build as they play from the device plugin (`shaders.status`), offers the build once after
 * such a game, keeps a Y row for it until the set is built, and opens Banana Native's launcher (`shaders.open`).
 * Banana Native ignores other apps' requests, so the last steps are the player's, and the dialog names them.
 */
enum class BananaShaderState(val wire: String) {
    /** No Banana Native pack for the title: never started there, or another engine plays it. */
    None("none"),

    /** Prepared, but missing shaders are built during play. */
    Partial("partial"),

    /** The whole set is built. */
    Full("full"),
    ;

    companion object {
        fun fromWire(wire: String?): BananaShaderState? = entries.firstOrNull { it.wire == wire }
    }
}

object BananaShadersCopy {
    const val row = "Shaders"
    const val rowValue = "Built as you play"
    const val open = "Open Banana Native"
    const val openFailed = "Couldn’t open Banana Native"
    const val openFailedBody = "Try again in a moment."

    fun title(game: String?) = if (game.isNullOrBlank()) "Build all shaders now?" else "Build all shaders for $game?"

    const val intro = "New scenes in this game can stay black for a while the first time, because its shaders are built as you play. " +
        "Banana Native, the engine inside Hokkaido, can build them all now. It can take half an hour or more, best on the charger, " +
        "and you can play while it builds."
    const val later = "You can also do this later from Y › Shaders."

    // Banana Native's game page leads with a Shaders row of its own, which only explains them. The build runs in
    // Banana Native's own service and waits out a game building shaders as it plays, so leaving it is fine.
    // Its progress card then offers Play, which would start the game outside Foldcade: Home comes back here.
    const val steps = "1. In Banana Native, choose the game’s tile. It may show only its first letter.\n" +
        "2. Choose Storage, then Prepare again. The Shaders row at the top can’t build them.\n" +
        "3. Choose Build shaders, then press Home, not Play, so your save syncs. It keeps building."

    /** After play, the offer comes once, so it says where the choice stays. */
    fun body(afterPlay: Boolean) = listOfNotNull(intro, later.takeIf { afterPlay }).joinToString(" ") + "\n" + steps
}

/**
 * Offered after play, once a game, and from Y's Shaders row. It opens on Open Banana Native; Back is Not now.
 * [afterPlay] adds where the choice stays, since the offer isn't made again.
 */
fun buildShadersDialog(screen: HostScreen, game: String?, afterPlay: Boolean = false): DialogState = DialogState(
    kind = DialogKind.BuildShaders,
    title = BananaShadersCopy.title(game),
    body = BananaShadersCopy.body(afterPlay),
    buttons = listOf(DialogButton.OpenBanana, DialogButton.NotNow),
    index = 0,
    safeIndex = 1,
    screen = screen,
    subject = game,
)
