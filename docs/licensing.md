# Licensing

Foldcade's original code, artwork, and music are licensed under [MIT](../LICENSE). This includes the app, plugin API, bundled plugins, samples, tools, Afterglow's original theme assets and shaders, and the Lanternlight composition. Include the MIT copyright and permission notice when distributing copies or substantial portions of this work.

## Themes

A theme is a resource pack. Its manifest, images, and sounds are data. Optional AGSL shaders are graphics program source; themes do not load Java, Kotlin, DEX, or native application code. Theme authors may choose any license for their original work. Retain the MIT notice when reusing Foldcade's original assets or shaders.

Afterglow includes its [MIT license](../themes/afterglow/LICENSE) and the separate [SIL Open Font License](../themes/afterglow/OFL-Nunito.txt) for Nunito Regular. See [credits](../licenses/CREDITS.md) and the [theme author guide](themes.md).

## Plugins and API

The published plugin API is the `:api` module. It is [MIT licensed](../api/LICENSE), as are the bundled plugins and samples. The API JAR includes the MIT notice in `META-INF/LICENSE`.

Plugin authors may choose any license for their original work. Retain the MIT notice when reusing Foldcade code. No special licensing exception is needed.

## Third-party material

- Nunito Regular remains under the [SIL Open Font License](../themes/afterglow/OFL-Nunito.txt).
- MuseScore General remains under its [MIT license and acknowledgements](../licenses/MuseScore_General_License.md). Retain these notices for the rendered home music.
- Dependencies retain their own licenses and notices.
- XZ for Java (`org.tukaani:xz`) decompresses raw LZMA inside PlayStation 2 CHD images for the ARMSX2 plugin. It is under the [BSD Zero Clause License](https://opensource.org/license/0bsd). The notice is in [credits](../licenses/CREDITS.md).
- zstd-jni (`com.github.luben:zstd-jni`) decompresses Wii U `.wua` blocks for the Fractal plugin. It is under the BSD 2-Clause License and includes Zstandard, under the BSD 3-Clause License. Both notices are in [zstd_LICENSE.md](../licenses/zstd_LICENSE.md).

The APK bundles Foldcade's MIT notice, the MuseScore General notice, and the zstd-jni and Zstandard notices, and displays them on the Licenses screen. The bundled Afterglow ZIP includes its MIT notice and Nunito's OFL notice. Full credits are in [licenses/CREDITS.md](../licenses/CREDITS.md).
