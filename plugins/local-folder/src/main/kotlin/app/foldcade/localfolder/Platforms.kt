package app.foldcade.localfolder

import java.util.Locale

/**
 * A platform a local folder can classify a game into.
 * [id] is stable. [name] is the label shown with the file name.
 */
data class FolderPlatform(
    val id: String,
    val name: String,
)

internal const val NINTENDO_64_PLATFORM_ID = "nintendo-64"
internal val NINTENDO_64_ROM_EXTENSIONS = setOf("n64", "z64", "v64")
internal const val NINTENDO_SWITCH_2_PLATFORM_ID = "nintendo-switch-2"

/**
 * Foldcade's folder and extension map.
 * A unique extension classifies a file on its own.
 * zip, 7z, iso, and other shared suffixes need a platform folder.
 * Display metadata is not part of this map.
 */
internal object PlatformCatalog {
    private val ownSpecs: List<PlatformSpec> = listOf(
        spec(
            id = "game-boy",
            name = "Game Boy",
            folders = setOf("gb", "game boy", "gameboy"),
            extensions = setOf("gb"),
            aliases = setOf("gb"),
        ),
        spec(
            id = "game-boy-color",
            name = "Game Boy Color",
            folders = setOf("gbc", "game boy color", "gameboy color"),
            extensions = setOf("gbc"),
            aliases = setOf("gbc"),
        ),
        spec(
            id = "game-boy-advance",
            name = "Game Boy Advance",
            folders = setOf("gba", "game boy advance", "gameboy advance"),
            extensions = setOf("gba"),
            aliases = setOf("gba"),
        ),
        spec(
            id = "nes",
            name = "NES",
            folders = setOf("nes", "famicom", "nintendo entertainment system"),
            extensions = setOf("nes", "fds"),
            aliases = setOf("famicom"),
        ),
        spec(
            id = "snes",
            name = "SNES",
            folders = setOf(
                "snes",
                "super nintendo",
                "super nintendo entertainment system",
                "super famicom",
            ),
            extensions = setOf("sfc", "smc"),
            aliases = setOf("sfam"),
        ),
        spec(
            id = NINTENDO_64_PLATFORM_ID,
            name = "Nintendo 64",
            folders = setOf("n64", "nintendo 64"),
            extensions = NINTENDO_64_ROM_EXTENSIONS,
            aliases = setOf("n64"),
        ),
        spec(
            id = "gamecube",
            name = "GameCube",
            folders = setOf("gamecube", "game cube", "gc", "ngc"),
            extensions = setOf("gcm"),
            folderOnlyExtensions = setOf("iso", "rvz"),
            aliases = setOf("ngc"),
        ),
        spec(
            id = "wii",
            name = "Wii",
            folders = setOf("wii", "nintendo wii"),
            extensions = setOf("wbfs"),
            folderOnlyExtensions = setOf("iso", "rvz"),
        ),
        spec(
            id = "wiiu",
            name = "Wii U",
            folders = setOf("wiiu", "wii u", "nintendo wii u"),
            // Fractal opens these, an .rpx and a homebrew .wuhb anywhere, and an .iso in a Wii U folder.
            // A game kept as code, content and meta folders is one game (FolderScan.kt).
            extensions = setOf("wua", "wux", "wud", "rpx", "wuhb"),
            folderOnlyExtensions = setOf("iso"),
            // Fractal opens no zip or 7z.
            sharedArchives = false,
        ),
        spec(
            id = "xbox360",
            name = "Xbox 360",
            folders = setOf("xbox360", "xbox 360"),
            // Xendroid+ opens an XGD .iso or a .zar, and folder games (FolderScan.kt). Never a zip or 7z.
            folderOnlyExtensions = setOf("iso", "zar"),
            sharedArchives = false,
        ),
        spec(
            id = "nintendo-switch",
            name = "Nintendo Switch",
            folders = setOf("switch", "nintendo switch", "nsw"),
            extensions = setOf("nsp", "xci", "nutshell"),
            // Both Switch generations use these. Only a named system folder disambiguates them.
            folderOnlyExtensions = setOf("nsz", "xcz", "nup"),
            // RomM's slug is switch.
            aliases = setOf("switch"),
        ),
        spec(
            id = NINTENDO_SWITCH_2_PLATFORM_ID,
            name = "Nintendo Switch 2",
            folders = setOf("switch2", "switch 2", "nintendo switch 2", "nsw2"),
            // A Switch 2 .nsp or .xci has the same container as a Switch one, and its title can't
            // be read without the console's keys, so only its folder says which system it is for.
            folderOverrides = setOf("nsp", "xci"),
            // Hokkaido also opens compressed packages and .nup files. It doesn't open a zip or 7z.
            // A game dumped as folders is one game (Switch2Dump.kt).
            folderOnlyExtensions = setOf("nsz", "xcz", "nup"),
            sharedArchives = false,
            // IGDB's slug is switch-2.
            aliases = setOf("switch-2", "switch2"),
        ),
        spec(
            id = "nintendo-ds",
            name = "Nintendo DS",
            folders = setOf("ds", "nds", "nintendo ds", "dsi", "nintendo dsi"),
            extensions = setOf("nds", "dsi"),
            // RomM's slug is nds. The scan still stores nintendo-ds.
            aliases = setOf("nds"),
        ),
        spec(
            id = "nintendo-3ds",
            name = "Nintendo 3DS",
            folders = setOf("3ds", "n3ds", "nintendo 3ds", "new 3ds", "new nintendo 3ds"),
            // .3ds is best-effort. Decrypted .cci and .zcci are the formats to prefer.
            extensions = setOf("cci", "zcci", "3ds"),
            // RomM's slug is 3ds. new-nintendo-3ds is the same platform.
            // n3ds stays as a folder-style alias.
            aliases = setOf("3ds", "n3ds", "new-nintendo-3ds"),
        ),
        spec(
            id = "playstation",
            name = "PlayStation",
            folders = setOf("ps1", "psx", "playstation"),
            // .m3u is the multi-disc game. The scan hides the files that playlist names.
            folderOnlyExtensions = setOf("cue", "chd", "pbp", "img", "iso", "m3u"),
            aliases = setOf("psx"),
        ),
        spec(
            id = "playstation-2",
            name = "PlayStation 2",
            folders = setOf("ps2", "playstation 2"),
            folderOnlyExtensions = setOf("iso", "chd", "m3u"),
            aliases = setOf("ps2"),
        ),
        spec(
            id = "playstation-3",
            name = "PlayStation 3",
            folders = setOf("ps3", "playstation 3"),
            folderOnlyExtensions = setOf("iso"),
            // RomM's slug is ps3.
            aliases = setOf("ps3"),
        ),
        spec(
            id = "psp",
            name = "PSP",
            folders = setOf("psp", "playstation portable"),
            extensions = setOf("cso"),
            folderOnlyExtensions = setOf("iso", "pbp"),
        ),
        spec(
            id = "genesis",
            name = "Sega Genesis",
            folders = setOf("genesis", "mega drive", "megadrive", "md"),
            extensions = setOf("gen", "smd"),
            // These suffixes are ambiguous outside a Genesis folder.
            folderOnlyExtensions = setOf("md"),
            aliases = setOf("genesis-slash-megadrive"),
        ),
        spec(
            id = "master-system",
            name = "Sega Master System",
            folders = setOf("master system", "sega master system", "sms"),
            extensions = setOf("sms"),
            aliases = setOf("sms"),
        ),
        spec(
            id = "game-gear",
            name = "Sega Game Gear",
            folders = setOf("game gear", "gamegear", "gg"),
            extensions = setOf("gg"),
            aliases = setOf("gamegear"),
        ),
        spec(
            id = "saturn",
            name = "Sega Saturn",
            folders = setOf("saturn", "sega saturn"),
            folderOnlyExtensions = setOf("cue", "chd", "iso", "ccd", "mds", "m3u"),
        ),
        spec(
            id = "dreamcast",
            name = "Sega Dreamcast",
            folders = setOf("dreamcast", "sega dreamcast", "dc"),
            extensions = setOf("gdi", "cdi"),
            folderOnlyExtensions = setOf("chd", "cue", "iso", "m3u"),
            // RomM's slug is dc.
            aliases = setOf("dc"),
        ),
        // Systems RetroArch runs. Folder names follow ES-DE; aliases are RomM's slugs.
        spec(
            id = "sega-cd",
            name = "Sega CD",
            folders = setOf("segacd", "sega cd", "megacd", "mega cd", "megacdjp"),
            folderOnlyExtensions = setOf("cue", "chd", "iso", "m3u"),
            aliases = setOf("segacd"),
        ),
        spec(
            id = "sega-32x",
            name = "Sega 32X",
            folders = setOf("sega32x", "sega 32x", "32x", "sega32xjp", "sega32xna"),
            extensions = setOf("32x"),
            aliases = setOf("sega32"),
        ),
        spec(
            id = "pc-engine",
            name = "PC Engine",
            folders = setOf("pcengine", "pc engine", "tg16", "turbografx16", "turbografx 16"),
            extensions = setOf("pce", "sgx"),
            aliases = setOf("tg16"),
        ),
        spec(
            id = "pc-engine-cd",
            name = "PC Engine CD",
            folders = setOf("pcenginecd", "pc engine cd", "tg cd", "turbografx cd"),
            folderOnlyExtensions = setOf("cue", "chd", "ccd", "m3u"),
            aliases = setOf("turbografx-cd"),
        ),
        spec(
            id = "atari-2600",
            name = "Atari 2600",
            folders = setOf("atari2600", "atari 2600", "a2600"),
            extensions = setOf("a26"),
            aliases = setOf("atari2600"),
        ),
        spec(
            id = "atari-7800",
            name = "Atari 7800",
            folders = setOf("atari7800", "atari 7800", "a7800"),
            extensions = setOf("a78"),
            aliases = setOf("atari7800"),
        ),
        spec(
            id = "atari-lynx",
            name = "Atari Lynx",
            folders = setOf("atarilynx", "atari lynx", "lynx"),
            extensions = setOf("lnx"),
            aliases = setOf("lynx"),
        ),
        spec(
            id = "neo-geo-pocket",
            name = "Neo Geo Pocket",
            folders = setOf("ngp", "neo geo pocket"),
            extensions = setOf("ngp"),
        ),
        spec(
            id = "neo-geo-pocket-color",
            name = "Neo Geo Pocket Color",
            folders = setOf("ngpc", "neo geo pocket color"),
            extensions = setOf("ngc", "ngpc"),
        ),
        spec(
            id = "wonderswan",
            name = "WonderSwan",
            folders = setOf("wonderswan", "wonder swan", "ws"),
            extensions = setOf("ws"),
        ),
        spec(
            id = "wonderswan-color",
            name = "WonderSwan Color",
            folders = setOf("wonderswancolor", "wonderswan color", "wonder swan color", "wsc"),
            extensions = setOf("wsc"),
        ),
        spec(
            id = "virtual-boy",
            name = "Virtual Boy",
            folders = setOf("virtualboy", "virtual boy", "vb"),
            extensions = setOf("vb", "vboy"),
            aliases = setOf("virtualboy"),
        ),
        spec(
            id = "colecovision",
            name = "ColecoVision",
            folders = setOf("colecovision", "coleco"),
            extensions = setOf("col"),
        ),
    )

    /** Each platform with the system folder names other frontends write too, see [FRONTEND_FOLDERS]. */
    val specs: List<PlatformSpec> = ownSpecs.map { spec ->
        spec.copy(folders = spec.folders + FRONTEND_FOLDERS[spec.platform.id].orEmpty())
    }

    val byId: Map<String, PlatformSpec>
    private val byFolder: Map<String, FolderPlatform>
    private val byExtension: Map<String, FolderPlatform>

    init {
        val ids = LinkedHashMap<String, PlatformSpec>()
        val names = LinkedHashSet<String>()
        val folders = LinkedHashMap<String, FolderPlatform>()
        val extensions = LinkedHashMap<String, FolderPlatform>()
        val unique = HashSet<String>()
        for (spec in specs) {
            require(ids.put(spec.platform.id, spec) == null) {
                "Duplicate platform id ${spec.platform.id}"
            }
            require(names.add(spec.platform.name)) {
                "Duplicate platform name ${spec.platform.name}"
            }
            for (folder in spec.folders) {
                for (key in folderKeys(folder)) {
                    val prior = folders.put(key, spec.platform)
                    require(prior == null || prior == spec.platform) {
                        "Folder '$key' is claimed by ${prior?.id} and ${spec.platform.id}"
                    }
                }
            }
            for (ext in spec.extensions) {
                require(ext == normalizeExtension(ext)) { "Extension '$ext' is not normalized" }
                require(ext !in SHARED_ARCHIVES) { "Extension '$ext' is a shared archive" }
                require(ext !in NEVER_EXTENSIONS) { "Extension '$ext' cannot be a game" }
                require(extensions.put(ext, spec.platform) == null) {
                    "Extension '$ext' is claimed twice"
                }
                unique += ext
            }
            for (ext in spec.folderOnlyExtensions) {
                require(ext == normalizeExtension(ext)) { "Extension '$ext' is not normalized" }
                require(ext !in SHARED_ARCHIVES) { "Extension '$ext' is a shared archive" }
                require(ext !in NEVER_EXTENSIONS) { "Extension '$ext' cannot be a game" }
                require(ext !in spec.extensions) { "Extension '$ext' is both unique and shared" }
            }
        }
        for (spec in specs) {
            for (ext in spec.folderOnlyExtensions) {
                require(ext !in unique) { "Extension '$ext' is unique and also folder-only" }
            }
            for (ext in spec.folderOverrides) {
                val owner = extensions[ext]
                require(owner != null && owner != spec.platform) { "Override $ext on ${spec.platform.id} must be an extension of another platform" }
            }
        }
        val claimed = LinkedHashMap<String, String>()
        for (spec in specs) {
            claimed[spec.platform.id.lowercase(Locale.ROOT)] = spec.platform.id
        }
        for (spec in specs) {
            for (alias in spec.aliases) {
                require(alias.isNotEmpty() && alias == alias.lowercase(Locale.ROOT)) {
                    "Alias '$alias' is not a lowercase id"
                }
                val prior = claimed.put(alias, spec.platform.id)
                require(prior == null) {
                    "Alias '$alias' on ${spec.platform.id} collides with $prior"
                }
            }
        }
        byId = ids
        byFolder = folders
        byExtension = extensions
    }

    fun platformForFolderKey(key: String): FolderPlatform? = byFolder[key]

    fun platformForUniqueExtension(extension: String): FolderPlatform? = byExtension[extension]
}

/**
 * System folder names that frontends lay ROMs out by, beyond Foldcade's own. A found
 * ROM root (`ROMs`, `Emulation/roms`) holds one of these per system.
 *
 * - ES-DE's short names, from its Android `es_systems.xml`
 *   (https://gitlab.com/es-de/emulationstation-de/-/blob/master/resources/systems/android/es_systems.xml);
 * - Batocera's, from `es_systems.yml`
 *   (https://github.com/batocera-linux/batocera.linux/blob/master/package/batocera/emulationstation/batocera-es-system/es_systems.yml);
 * - RetroArch's, which names playlists and thumbnail folders after libretro-database
 *   systems such as "Nintendo - Game Boy Advance"
 *   (https://github.com/libretro/libretro-database/tree/master/rdb).
 *
 * Names Foldcade's own list already holds are left out.
 */
internal val FRONTEND_FOLDERS: Map<String, Set<String>> = mapOf(
    "game-boy" to setOf("Nintendo - Game Boy"),
    "game-boy-color" to setOf("Nintendo - Game Boy Color"),
    "game-boy-advance" to setOf("Nintendo - Game Boy Advance"),
    "nes" to setOf("fds", "Nintendo - Nintendo Entertainment System", "Nintendo - Family Computer Disk System"),
    "snes" to setOf("sfc", "snesna", "Nintendo - Super Nintendo Entertainment System"),
    "nintendo-64" to setOf("Nintendo - Nintendo 64"),
    "gamecube" to setOf("Nintendo - GameCube"),
    "wii" to setOf("Nintendo - Wii"),
    "nintendo-ds" to setOf("Nintendo - Nintendo DS"),
    "nintendo-3ds" to setOf("Nintendo - Nintendo 3DS"),
    "playstation" to setOf("Sony - PlayStation"),
    "playstation-2" to setOf("Sony - PlayStation 2"),
    "playstation-3" to setOf("Sony - PlayStation 3"),
    "psp" to setOf("Sony - PlayStation Portable"),
    "genesis" to setOf("megadrivejp", "Sega - Mega Drive - Genesis"),
    "master-system" to setOf("mark3", "Sega - Master System - Mark III"),
    "game-gear" to setOf("Sega - Game Gear"),
    "saturn" to setOf("saturnjp", "Sega - Saturn"),
    "dreamcast" to setOf("Sega - Dreamcast"),
    "sega-cd" to setOf("Sega - Mega-CD - Sega CD"),
    "sega-32x" to setOf("Sega - 32X"),
    "pc-engine" to setOf("NEC - PC Engine - TurboGrafx 16"),
    "pc-engine-cd" to setOf("NEC - PC Engine CD - TurboGrafx-CD"),
    "atari-2600" to setOf("Atari - 2600"),
    "atari-7800" to setOf("Atari - 7800"),
    "atari-lynx" to setOf("Atari - Lynx"),
    "neo-geo-pocket" to setOf("SNK - Neo Geo Pocket"),
    "neo-geo-pocket-color" to setOf("SNK - Neo Geo Pocket Color"),
    "wonderswan" to setOf("wswan", "Bandai - WonderSwan"),
    "wonderswan-color" to setOf("wswanc", "Bandai - WonderSwan Color"),
    "virtual-boy" to setOf("Nintendo - Virtual Boy"),
    "colecovision" to setOf("Coleco - ColecoVision"),
)

internal data class PlatformSpec(
    val platform: FolderPlatform,
    val folders: Set<String>,
    val extensions: Set<String>,
    val folderOnlyExtensions: Set<String>,
    val aliases: Set<String>,
    /** Its folder takes a zip or 7z as a game, see [SHARED_ARCHIVES]. */
    val sharedArchives: Boolean = true,
    /**
     * Another platform's own extensions that this platform's folder takes as its games, as a Switch 2
     * folder takes .nsp and .xci. Outside the folder those files stay the other platform's.
     */
    val folderOverrides: Set<String> = emptySet(),
)

/** Archives need a platform folder. melonDS opens zip and 7z; so does every other folder here but Xbox 360's. */
internal val SHARED_ARCHIVES: Set<String> = setOf("zip", "7z")

/**
 * Sidecars and disc tracks. A .bin next to a .cue is the track, not a second game.
 * .md is absent on purpose: inside a Genesis folder it is a ROM extension.
 */
internal val NEVER_EXTENSIONS: Set<String> = setOf(
    "sav",
    "srm",
    "dsv",
    "state",
    "png",
    "jpg",
    "jpeg",
    "gif",
    "webp",
    "bmp",
    "txt",
    "nfo",
    "xml",
    "json",
    "html",
    "pdf",
    "mp3",
    "ogg",
    "wav",
    "mp4",
    "url",
    "cfg",
    "ini",
    "toml",
    "m3u8",
    "bin",
    "exe",
    "apk",
)

internal val DOC_STEMS: Set<String> = setOf(
    "readme",
    "read me",
    "license",
    "licence",
    "copying",
    "changelog",
    "notice",
    "authors",
)

internal fun folderKeys(alias: String): Set<String> {
    val normalized = normalizeFolderName(alias)
    if (normalized.isEmpty()) return emptySet()
    val compact = normalized.replace(" ", "")
    return if (compact == normalized) setOf(normalized) else setOf(normalized, compact)
}

internal fun normalizeFolderName(raw: String): String {
    val withoutNotes = raw.lowercase(Locale.ROOT).replace(Regex("\\([^)]*\\)"), " ")
    return withoutNotes
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
        .replace(Regex(" +"), " ")
}

internal fun normalizeExtension(raw: String): String =
    raw.trim().removePrefix(".").lowercase(Locale.ROOT)

internal fun fileExtension(displayName: String): String? {
    val name = displayName.trim()
    if (name.startsWith('.')) return null
    val dot = name.lastIndexOf('.')
    if (dot <= 0 || dot == name.lastIndex) return null
    return name.substring(dot + 1).lowercase(Locale.ROOT)
}

/**
 * The title a ROM file name reads as. No-Intro and TOSEC names put region,
 * language, version, and dump notes in parentheses and brackets after the
 * name, so the title stops at the first group. A disc or side tag stays, so
 * the discs of one game still read apart. "Legend of Zelda, The - …"
 * reads "The Legend of Zelda - …". A name with no spaces turns underscores
 * into spaces. The whole name stays on [FolderGame.fileName].
 */
internal fun titleFromFileName(displayName: String): String = titleFromStem(fileStem(displayName))

internal fun titleFromStem(stem: String): String {
    val cut = TAG_GROUP.find(stem)?.range?.first?.takeIf { it > 0 }
    var title = (if (cut != null) stem.substring(0, cut) else stem).trim()
    if (' ' !in title) title = title.replace('_', ' ')
    title = TRAILING_ARTICLE.replace(title) { match ->
        val (name, article, rest) = match.destructured
        "$article $name$rest"
    }
    if (title.isBlank()) return stem
    val disc = DISC_TAG.find(stem, startIndex = cut ?: stem.length)?.value
    return if (disc != null) "$title $disc" else title
}

/** The file name without its last extension. */
internal fun fileStem(displayName: String): String {
    val name = displayName.trim()
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return name
    return name.substring(0, dot)
}

private val TAG_GROUP = Regex("""\s*[(\[]""")
private val DISC_TAG = Regex("""\((?:Dis[ck]|Side) [0-9A-Z]+(?: of [0-9]+)?\)""", RegexOption.IGNORE_CASE)
private val TRAILING_ARTICLE = Regex("""^(.+?), (The|A|An)((?: - .*)?)$""")

/** Folder title, ignoring a trailing "roms". "3ds" does not match "nds". */
fun platformFromFolderName(folderName: String): FolderPlatform? {
    val normalized = normalizeFolderName(folderName)
    if (normalized.isEmpty()) return null
    val stripped = when {
        normalized.endsWith(" roms") -> normalized.removeSuffix(" roms").trim()
        normalized.endsWith(" rom") -> normalized.removeSuffix(" rom").trim()
        else -> normalized
    }
    val keys = LinkedHashSet<String>()
    for (value in listOf(normalized, stripped)) {
        if (value.isEmpty()) continue
        keys += value
        keys += value.replace(" ", "")
    }
    return keys.firstNotNullOfOrNull { PlatformCatalog.platformForFolderKey(it) }
}

/**
 * Platform for an extension that belongs to one system.
 * zip, 7z, iso, chd, and other shared suffixes return null.
 */
fun platformFromExtension(extension: String): FolderPlatform? {
    val ext = normalizeExtension(extension)
    if (ext.isEmpty() || ext in NEVER_EXTENSIONS || ext in SHARED_ARCHIVES) return null
    return PlatformCatalog.platformForUniqueExtension(ext)
}

internal fun resolvePlatform(extension: String, folder: FolderPlatform?): FolderPlatform? {
    val ext = normalizeExtension(extension)
    if (ext == "bin" && folder?.id == "genesis") return folder
    if (ext.isEmpty() || ext in NEVER_EXTENSIONS) return null
    val spec = folder?.let { PlatformCatalog.byId[it.id] }
    if (spec != null && spec.accepts(ext)) return spec.platform
    return PlatformCatalog.platformForUniqueExtension(ext)
}

private fun PlatformSpec.accepts(extension: String): Boolean =
    extension in extensions || extension in folderOverrides ||
        extension in folderOnlyExtensions ||
        (extension in SHARED_ARCHIVES && sharedArchives)

private fun spec(
    id: String,
    name: String,
    folders: Set<String>,
    extensions: Set<String> = emptySet(),
    folderOnlyExtensions: Set<String> = emptySet(),
    aliases: Set<String> = emptySet(),
    sharedArchives: Boolean = true,
    folderOverrides: Set<String> = emptySet(),
): PlatformSpec = PlatformSpec(
    platform = FolderPlatform(id, name),
    folders = folders,
    extensions = extensions,
    folderOnlyExtensions = folderOnlyExtensions,
    aliases = aliases,
    sharedArchives = sharedArchives,
    folderOverrides = folderOverrides,
)
