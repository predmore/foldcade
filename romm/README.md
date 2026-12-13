# RomM client

Pure JVM client for one RomM server. It is not a library backend and not a metadata provider. `:plugins:romm` is that wiring. The shell does not call this module.

Calls suspend on OkHttp. Cancelling the coroutine cancels the OkHttp call for the whole exchange, including a body copy, so a blocked read does not wait out the read timeout. Connect, read, and write timeouts bound every call. A same-scheme redirect is followed only when the target stays on the configured origin, so the bearer is not sent anywhere else. An HTTPS response is not followed onto HTTP, and an HTTP response is not followed onto HTTPS.

`:romm:test` depends on Animal Sniffer against the Android API 33 signature (`gummy-bears-api-33`). `testDebugUnitTest` runs that check. A class-file test also fails if the module references `java.net.http`.

## Pinned server

Tested against RomM **5.4.0**, the first stable release with save sync. The pinned major is **5**.

Browse, download, and device-code sign-in work on any 5.x. Platform objects from stable 5.3.1 omit `abbreviation` and `alternative_names`. Those fields are optional: the abbreviation falls back to the slug, and missing names are an empty list.

Save sync needs **5.4.0** or newer. `POST /api/sync/negotiate` reads `info.version` from `/openapi.json` first. If that major is greater than 5, the client throws `RommProtocolMismatch` and does not negotiate. The exception carries the server version and the tested major so a later screen can show the mismatch. If the server is older than 5.4.0, the client throws `RommUnsupportedServer` with "server too old for save sync" and does not open a session. A newer minor of major 5, such as 5.9.0, is still negotiated. A pre-release tag is ignored, so `5.4.0-beta.1` counts as 5.4.0.

RomM 5.1's device-sync document uses a different body. This client does not speak it. A 5.4 response that is missing the tested fields, including `total_delete`, fails to parse and is not applied. Older servers never reach that parser.

Stable 5.3.x is refused on purpose. Its negotiate has no `emulators` filter, so a slot could pair with another emulator's save; it has no `restore_unlisted` or `total_delete`; and it decides from timestamps alone. 5.2 has no `rom_ids`, so it would offer every game's saves.

`src/test/resources/fixtures/openapi-5.4.0.json` is the `/openapi.json` a RomM 5.4.0 server serves. `RommOpenApiContractTest` checks the paths and fields this client calls. Every one of them matches the `5.4.0-alpha.2` document this client was first written against.

HTTP 401 is `RommUnauthorized` and HTTP 403 is `RommForbidden`. Both extend `RommHttpException`. Other statuses stay `RommHttpException`.

## What it calls

Paths below are on the 5.4.0 schema and in the 5.4 docs for authentication, downloads, and device sync.

| Call | Path |
| --- | --- |
| Version gate | `GET /openapi.json` |
| Reachability | `GET /api/heartbeat` |
| Device-code sign-in | `POST /api/auth/device/init`, `POST /api/auth/device/token` |
| Platforms | `GET /api/platforms` |
| ROMs | `GET /api/roms` |
| One ROM | `GET /api/roms/{id}/simple` |
| Cover search for any game | `GET /api/search/cover?search_term=...` |
| ROM bytes | `GET /api/roms/{id}/content/{file_name}?purpose=play` |
| Register | `POST /api/devices`, `PUT /api/devices/{device_id}` |
| Negotiate | `POST /api/sync/negotiate` |
| Save bytes | `POST /api/saves`, `GET /api/saves/{id}/content` |
| Confirm a download | `POST /api/saves/{id}/downloaded` |
| Finish the session | `POST /api/sync/sessions/{id}/complete` |
| Cover art | `GET` the artwork address, on the origin only, with no token |

`format` is never sent. A 202 from a conversion is surfaced and not retried. Multi-file downloads pass `file_ids` on the ROM content path. A finished file must match the size and MD5 RomM lists for it, is synced to storage before it is renamed into place, and gets a `.verified` marker. A cached file is reused only while its marker matches RomM's hash. A `.partial` file is resumed with `Range` and `If-Range`, using the `ETag` or `Last-Modified` of its first response; without one, or when a 206 starts at the wrong offset, it starts over. Two downloads of one file take turns. A caller can pass `progress` to hear the bytes as they arrive, with the total from RomM's file list or the response, then `RomProgress.Checking` while the hash is computed.

Device registration uses client slug `foldcade`, platform `android`, and `sync_mode` `api`. A stored device id whose client version still matches is left alone. `POST /api/devices` sends `allow_existing`. A 409 `device_exists` response is reused, including its `device_id`. The RomM plugin keeps the device id for each origin in app storage, and sends a random per-install host name, so a restart keeps one device and RomM keeps its sync history.

Device-code scopes: `roms.read`, `platforms.read`, `assets.read`, `assets.write`, `devices.read`, `devices.write`, `firmware.read`. `platforms.read` is the scope `GET /api/platforms` declares. `firmware.read` is not used yet. `roms.user.read` and `collections.read` are not requested until a feature needs them. Play sessions, `roms.user.write`, and `tasks.run` are not requested. Username and password are not sent.

Negotiate sends `restore_unlisted: false`. Pass `emulators` for the player that will load the save (`azahar`, `melonds`) so a different emulator's file in the same slot is not paired. `rom_ids` limits downloads to that game.

For compatible Switch account saves, Foldcade uses the existing `eden` emulator tag and `savedata` slot for both Eden and Peanuts Native. Both read a ZIP rooted at the game's title ID. On upload, `LocalSave.localPlayerId` lets the ledger remember which player wrote the bytes even when the server tag is shared.

`SaveLedger` records, per slot, the hash this device last agreed with RomM. RomM decides from timestamps and a device clock can be wrong, so a local save whose hash differs from its ledger entry is never overwritten without being kept: a download over it becomes a conflict, and a no-op that would leave it behind a different server copy uploads it. A slot with no ledger entry counts as unsynced.

A conflict uploads the local bytes under a unique file name with a null slot, then writes the server copy. The unique name keeps a second archive from replacing the first, and the ledger keeps a retry from archiving the same bytes twice. It does not send `overwrite=true`. A downloaded save must match `server_content_hash` before it replaces anything, and the file it replaces is copied into a `.trash` directory beside it first. A delete matches rom id, slot, file name, and emulator, then moves that file into `.trash`. Each `.trash` keeps its newest ten files.

An upload that cannot reach the server is not copied anywhere. The save stays unsynced in the ledger, and the next negotiate decides again. Replaying a stored copy later could put an old save back on top of a newer one, because RomM promotes any earlier version whose bytes match an upload.

Playtime is omitted from the complete call. Remote install, states, and format conversion are not implemented.
