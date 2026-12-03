// SPDX-License-Identifier: MIT

package app.foldcade.api.plugin

/**
 * Digests reported for one game file. Null means the library has no digest
 * for that algorithm. Digests use lowercase hexadecimal. The file name
 * identifies the file within its game listing. Added in API minor 30.
 */
data class RomFileHashes(
    val fileName: String,
    val sha1: String?,
    val md5: String?,
    val crc: String?,
)

/** A disc or title ID known for a file, including its name when the ID is unknown. Added in minor 31. */
data class RomFileIdentity(val fileName: String, val gameId: String? = null, val titleId: String? = null)
