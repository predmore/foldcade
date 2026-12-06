package app.foldcade.localfolder

import java.util.Locale

/**
 * How many bytes of a possible Xbox 360 package the folder adapter reads: the STFS magic at 0
 * and the first display name, 0x80 bytes of UTF-16BE at 0x411.
 */
const val XBOX_360_PACKAGE_HEADER_BYTES: Int = 0x491

/**
 * The start of an extensionless file in a `00007000` (Games on Demand) or `000D0000` (arcade)
 * folder, read by the folder adapter for the scan. Compared by its bytes, so a [FolderEntry]
 * that holds one stays a value.
 */
class Xbox360PackageHeader(bytes: ByteArray) {
    private val prefix = bytes.copyOf(minOf(bytes.size, XBOX_360_PACKAGE_HEADER_BYTES))

    /** `CON `, `LIVE` or `PIRS`: an STFS package, not the data beside it. */
    internal fun hasPackageMagic(): Boolean =
        prefix.size >= 4 && String(prefix, 0, 4, Charsets.US_ASCII) in PACKAGE_MAGIC

    /** The package's first display name, or null when it is blank or not plain text. */
    internal fun displayName(): String? {
        if (prefix.size < XBOX_360_PACKAGE_HEADER_BYTES) return null
        val name = String(prefix, DISPLAY_NAME, XBOX_360_PACKAGE_HEADER_BYTES - DISPLAY_NAME, Charsets.UTF_16BE)
            .substringBefore('\u0000').trim()
        return name.takeIf { it.isNotEmpty() && it.none { char -> char == '\uFFFD' || char.isISOControl() } }
    }

    override fun equals(other: Any?): Boolean = other is Xbox360PackageHeader && prefix.contentEquals(other.prefix)

    override fun hashCode(): Int = prefix.contentHashCode()

    private companion object {
        val PACKAGE_MAGIC = setOf("CON ", "LIVE", "PIRS")
        const val DISPLAY_NAME = 0x411
    }
}

private val CONTENT_TYPE_FOLDERS = setOf("00007000", "000D0000")
private val TITLE_ID = Regex("[0-9A-Fa-f]{8}")

/**
 * True for a file the folder adapter reads the header of: an extensionless file directly in a
 * `00007000` or `000D0000` folder. Any other file's bytes stay unread.
 */
fun isXbox360PackageCandidate(fileName: String, parentName: String): Boolean =
    fileName.isNotBlank() && '.' !in fileName && parentName.uppercase(Locale.ROOT) in CONTENT_TYPE_FOLDERS

/**
 * Where a package sits in an Xbox 360 folder: `[<above>/]<title id>/<content type>/<file>`.
 * [relativePath] is the file's path below the system folder. [above] is the folder that holds
 * the title id folder, or null when that is the system folder itself.
 */
internal class Xbox360PackagePlace(val titleId: String, val above: String?)

internal fun xbox360PackagePlace(relativePath: String): Xbox360PackagePlace? {
    val folders = relativePath.split('/').dropLast(1)
    if (folders.lastOrNull()?.uppercase(Locale.ROOT) !in CONTENT_TYPE_FOLDERS) return null
    val titleId = folders.getOrNull(folders.size - 2)?.takeIf(TITLE_ID::matches) ?: return null
    return Xbox360PackagePlace(titleId.uppercase(Locale.ROOT), folders.getOrNull(folders.size - 3))
}

/**
 * The document an Xbox 360 folder game starts from: a `default.xex`, or a package's extensionless
 * header file. Its name is no game's own, and Foldcade can't sync its saves.
 */
fun isXbox360FolderGameFile(name: String): Boolean =
    name.trim().equals("default.xex", ignoreCase = true) || '.' !in name
