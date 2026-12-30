# Covelit for Android 12.1 (versionCode 13)

Works with the Phase 12 script as it is (no redeploy).

- **Themes, in this order (app and widget):** Minimal, Mountain, Techie, Nature, Idea, Sunrise, Butterfly, Flower.
  Idea (yellow on black, a minimal bulb) replaces Yellow Thunder; a saved Yellow Thunder moves to Idea.
- **Drawer cover:** only the white Horus logo on pure black, centred, with a soft halo, a fine line under it and two
  faint arcs on the right, away from your picture.
- **APK:** GitHub Actions now uploads `Covelit-12.1.apk` (named from versionName). `COVELIT_SCRIPT_URL` is unchanged.
- **Updates that keep everyone signed in:** Android installs an update over the old app only if both are signed with
  the same key. GitHub's default debug key is new on every run, so add a team key once (below). From then on every
  APK installs in place and nobody is signed out.

## Add the team signing key (once)

On any PC with Java (keytool):

    keytool -genkeypair -v -keystore covelit-team.jks -alias covelit -keyalg RSA -keysize 2048 -validity 10000

Then in GitHub › Settings › Secrets and variables › Actions, add:
- `COVELIT_KEYSTORE_BASE64`: the file as base64 (PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("covelit-team.jks"))`)
- `COVELIT_KEYSTORE_PASSWORD`: the password you chose
- `COVELIT_KEY_ALIAS`: `covelit`

Keep covelit-team.jks and its password safe: every future update must be signed with it.
