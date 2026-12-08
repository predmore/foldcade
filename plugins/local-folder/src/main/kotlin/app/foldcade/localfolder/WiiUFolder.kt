package app.foldcade.localfolder

import java.util.Locale

/**
 * What a folder is, read from its children: a Wii U title kept as folders, as a disc's
 * files are dumped, is `code` holding its `.rpx`, `content`, and `meta` holding
 * `meta.xml`. Anything else is [NotOne], and the scan walks into it as usual.
 */
internal sealed interface WiiUFolder {
    data object NotOne : WiiUFolder

    /** An update or downloadable content, by the title id in its `meta.xml`: no game of its own. */
    data object AddOn : WiiUFolder

    /** A game, started from [rpx], named [title] when its `meta.xml` says, else by its folder. */
    data class Game(val code: FolderEntry, val rpx: FolderEntry, val title: String?) : WiiUFolder
}

/**
 * True for a Wii U `.rpx`. A game folder starts from `code/<name>.rpx`, and that name is the
 * game's engine, not the game: a USA and a Europe dump, or two games on one engine, share it.
 * So an `.rpx` is never a name that makes two games one.
 */
fun isWiiUSharedName(platformId: String, fileName: String): Boolean =
    platformId == "wiiu" && fileName.trim().endsWith(".rpx", ignoreCase = true)

/** `meta.xml` is a few kilobytes; more than this isn't one Foldcade reads. */
const val WII_U_META_MAX_BYTES: Int = 64 * 1024

/**
 * True for the files below a Wii U game folder the scan reads the text of: `meta/meta.xml`, for
 * the game's name and title id, and `code/cos.xml`, which names the `.rpx` the game starts from.
 */
fun isWiiUMetaFile(displayName: String, parentName: String): Boolean {
    val name = displayName.trim()
    val parent = parentName.trim()
    return name.equals(META_XML, ignoreCase = true) && parent.equals(META, ignoreCase = true) ||
        name.equals(COS_XML, ignoreCase = true) && parent.equals(CODE, ignoreCase = true)
}

/**
 * Reads [children] of one folder as a Wii U game folder, listing only its `code` and
 * `meta` folders, and only when `content` is beside them.
 */
internal fun wiiUFolder(children: List<FolderEntry>, childrenOf: (FolderEntry) -> List<FolderEntry>): WiiUFolder {
    fun folder(name: String) = children.firstOrNull { it.isDirectory() && it.displayName.trim().equals(name, ignoreCase = true) }
    val code = folder(CODE) ?: return WiiUFolder.NotOne
    val meta = folder(META) ?: return WiiUFolder.NotOne
    folder(CONTENT) ?: return WiiUFolder.NotOne
    val codeFiles = childrenOf(code)
    val executables = codeFiles
        .filter { !it.isDirectory() && it.documentUri.isNotBlank() && it.displayName.trim().endsWith(".rpx", ignoreCase = true) }
        .sortedBy { it.displayName.trim().lowercase(Locale.ROOT) }
    // The one cos.xml names, when it can be read; with a single .rpx there is nothing to choose.
    val named = codeFiles.firstOrNull { !it.isDirectory() && it.displayName.trim().equals(COS_XML, ignoreCase = true) }
        ?.text?.let(::wiiUExecutableOf)
    val rpx = executables.firstOrNull { named != null && it.displayName.trim().equals(named, ignoreCase = true) }
        ?: executables.firstOrNull()
        ?: return WiiUFolder.NotOne
    val xml = childrenOf(meta).firstOrNull { !it.isDirectory() && it.displayName.trim().equals(META_XML, ignoreCase = true) }
        ?: return WiiUFolder.NotOne
    val text = xml.text
    if (text != null && wiiUTitleIdOf(text)?.substring(0, 8) in ADD_ON_TITLES) return WiiUFolder.AddOn
    return WiiUFolder.Game(code, rpx, text?.let(::wiiUTitleOf))
}

/** The `.rpx` a `cos.xml` names in its `argstr`, or null when it names none or several. */
internal fun wiiUExecutableOf(cosXml: String): String? =
    ARGSTR.findAll(cosXml).map { it.groupValues[1].trim() }.filter { it.endsWith(".rpx", ignoreCase = true) && '/' !in it }
        .distinct().singleOrNull()

/** The 16-digit `title_id` in a `meta.xml`, lower case, or null when it names none or several. */
internal fun wiiUTitleIdOf(metaXml: String): String? =
    TITLE_ID.findAll(metaXml).map { it.groupValues[1].lowercase(Locale.ROOT) }.distinct().singleOrNull()

/** The English long name in a `meta.xml`, its lines joined, or null when it has none. */
internal fun wiiUTitleOf(metaXml: String): String? =
    LONG_NAME.find(metaXml)?.groupValues?.get(1)
        ?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")?.replace("&apos;", "'")
        ?.split('\n', '\r')?.map { it.trim() }?.filter { it.isNotEmpty() }?.joinToString(" ")
        ?.takeIf { it.isNotEmpty() && it.length <= 200 }

private const val CODE = "code"
private const val CONTENT = "content"
private const val META = "meta"
private const val META_XML = "meta.xml"
private const val COS_XML = "cos.xml"

/** An update's title id starts `0005000e`, downloadable content's `0005000c`. */
private val ADD_ON_TITLES = setOf("0005000e", "0005000c")

private val ARGSTR = Regex("""<argstr\b[^>]*>([^<]*)</argstr>""")
private val TITLE_ID = Regex("""<title_id\b[^>]*>\s*([0-9A-Fa-f]{16})\s*</title_id>""")
private val LONG_NAME = Regex("""<longname_en\b[^>]*>([^<]*)</longname_en>""")
