# Foldcade developer guide

- [Build and test Foldcade](building.md) for the Android SDK, Gradle tasks, and device testing.
- [Architecture and CI](architecture.md) for modules, startup and display behavior, and the check workflows.
- [Plugin API](plugins.md) for the Kotlin API and bundled providers. See [APK plugins](apk-plugins.md) and [device plugins](device-plugins.md) for separately installed plugins.
- [Integration references](#integration-references) for technical details and verification notes.
- [Theme author guide](themes.md) and [iconography](iconography.md) for custom themes and artwork.
- [Releases](releases.md) for versioning, update behavior, publishing, and signing.
- [Licensing](licensing.md) and [credits](../licenses/CREDITS.md) for Foldcade and its third-party material.
- [Contributing](../CONTRIBUTING.md) for pull requests and local checks.

## Integration references

- [Recomp catalog format and upstream evidence](recomp-catalog.md)
- [Save protection design](save-protection-design.md) and [save safety audit](save-safety-audit.md)
- [Storage hub design](storage-hub-design.md)
- [Local media and game details](local-media.md)

## Open with

A game’s Open with menu can save an installed Android app as its launcher. This
choice stays on the device and creates no catalog or update entry. A future
extension could let players supply their own catalog URL or plugin APK. None
would be bundled or recommended by Foldcade.
