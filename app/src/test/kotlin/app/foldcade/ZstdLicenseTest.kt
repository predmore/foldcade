package app.foldcade

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** zstd-jni's BSD-2-Clause and Zstandard's BSD-3-Clause notices must ship in the APK, which carries both. */
class ZstdLicenseTest {
    @Test
    fun theNoticeShipsFromTheLicenseFile() {
        val gradle = File("build.gradle.kts").readText()
        assertTrue(gradle.contains("licenses/zstd_LICENSE.md"))
        assertTrue(gradle.contains("\"$ZSTD_LICENSE_ASSET\""))
        assertFalse(File("src/main/assets/$ZSTD_LICENSE_ASSET").isFile)
        val notice = licenseFile().readText()
        assertTrue(notice.contains("Copyright (c) 2015-present, Luben Karavelov"))
        assertTrue(notice.contains("Copyright (c) Meta Platforms, Inc. and affiliates"))
        assertTrue(notice.contains("Redistributions in binary form must reproduce the above copyright notice"))
        // The notice names the version the app depends on.
        val catalog = File(licenseFile().parentFile.parentFile, "gradle/libs.versions.toml").readText()
        val version = Regex("""zstdJni = "([^"]+)"""").find(catalog)!!.groupValues[1]
        assertTrue(version, notice.contains("zstd-jni $version"))
    }

    private fun licenseFile(): File {
        val name = "licenses/$ZSTD_LICENSE_ASSET"
        val cwd = File(".").canonicalFile
        return listOf(File(cwd, "../$name"), File(cwd, name), File(cwd.parentFile, name))
            .firstOrNull { it.isFile }
            ?.canonicalFile
            ?: error("missing $name from $cwd")
    }
}
