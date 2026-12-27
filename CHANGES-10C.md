# Phase 10C (Android 10.0, versionCode 10)

New: `LoginActivity`, `Session`, `Crypto`, `Team`, `TeamSync`, `Avatars` (+ `AvatarView`), `CropActivity` (+ `CropView`),
`Push` (+ `CovelitMessagingService`), `Notifications` (+ `PokeActionReceiver`), `Meetings`, `Themes`,
layouts `activity_login`, `item_teammate`, `item_event`, icons (adaptive launcher from the Concept 3 logo,
`ic_stat_covelit`, nav icons), `drawable-nodpi/team_cover.jpg` (replace with a real team photo any time,
same name), `CHANGES-10C.md`.

Changed: `MainActivity` (top bar, drawer, Home order, Campaigns form + accordion, Team, Settings, drag reorder),
`activity_main.xml`, `item_task.xml` (drag handle), `CovelitApi` (token/secret split, DEACTIVATED/AUTH_REQUIRED),
`Sync` (team queue, local-only lists, reorder, sign-out cancel), `Store` (session, config, team status, theme, wipe),
`Campaign` (non-Paid rows: no PAN/invoice), `CovelitWidget`, `QuickAddActivity`, `PasteActivity`,
`AndroidManifest.xml`, `app/build.gradle.kts`, `build.gradle.kts`, `.github/workflows/build-apk.yml`, `.gitignore`, `README.md`.

Removed: Phase 9 `availability_get/set` team model (`TeamData`), `ic_launcher_fg.xml`.

Team actions use the session token; personal To-Do/Clips/Shelf/Links use your own script + secret (optional).
`app/google-services.json` is in the zip for local builds and is git-ignored; CI uses the `GOOGLE_SERVICES_JSON` secret.
