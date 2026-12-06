package app.foldcade.localfolder

const val XBOX_360_PACKAGE_HEADER_BYTES = 0x491

/** The bounded prefix of a package document. FolderEntry equality compares the bytes. */
class Xbox360PackageHeader(bytes: ByteArray) {
    private val prefix = bytes.copyOf()

    internal fun hasPackageMagic(): Boolean = prefix.size >= 4 &&
        String(prefix, 0, 4, Charsets.US_ASCII) in setOf("CON ", "LIVE", "PIRS")

    internal fun displayName(): String? {
        if (prefix.size < XBOX_360_PACKAGE_HEADER_BYTES) return null
        val name = String(prefix, 0x411, 0x80, Charsets.UTF_16BE).substringBefore('\u0000').trim()
        return name.takeIf { it.isNotEmpty() && '\uFFFD' !in it }
    }

    override fun equals(other: Any?): Boolean = other is Xbox360PackageHeader && prefix.contentEquals(other.prefix)
    override fun hashCode(): Int = prefix.contentHashCode()
}

private fun isContentType(name: String): Boolean = name == "00007000" || name.equals("000D0000", ignoreCase = true)

/** Only these documents need their header read by the folder adapter. */
fun isXbox360PackageCandidate(fileName: String, parentName: String): Boolean =
    fileName.isNotBlank() && '.' !in fileName && isContentType(parentName)

private val titleId = Regex("[A-Fa-f0-9]{8}")

/** The fallback name for a package or its data directory in the Xbox 360 system. */
internal fun xbox360PackageTitle(relativePath: String, parentName: String): String? {
    if (!isContentType(parentName)) return null
    val folders = relativePath.substringBeforeLast('/', "").split('/')
    if (folders.lastOrNull() != parentName) return null
    val id = folders.getOrNull(folders.size - 2)?.takeIf(titleId::matches) ?: return null
    return folders.getOrNull(folders.size - 3)?.let { titleFromStem(it.trim()) } ?: id
}
