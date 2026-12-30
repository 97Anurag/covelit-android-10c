# Covelit for Android 12.0 (Phase 12)

Needs the Phase 12 script.

- **Sign-in:** email + PIN + Phone Code (from Covelit on your PC). That one sign-in turns on team data and personal
  sync: To-Do, Clips, Shelf and Links. No Web app URL, no phone secret, no "Put your secret in the script first".
  Clear messages when the Phone Code is missing or doesn't match. A sign-in from before Phase 12 is asked to sign in
  again once, with the code.
- **Clips and Shelf** load at sign-in and sync both ways with the PC. A clip or link that can't reach Google stays on
  the phone and goes up with the next sync (never lost).
- **Account switch / sign-out:** clears To-Do, Clips, Shelf (with downloaded files), Links, waiting changes and sync
  jobs, cached team data and notifications. Nothing of the previous person syncs into the next account.
- **Admin only:** the team link override is hidden (long-press the version line in Settings, or the Horus logo on the
  sign-in screen). The link is built in with the `COVELIT_SCRIPT_URL` secret.
- **Drawer cover:** only the white Horus logo on pure black, with soft white light trails (no Covelit logo).
- **Horus footer logo:** a vector, sharp at any size, tinted for the theme.
- **8 themes** in the app and on the widget, the same as the PC. Light Pink Butterfly turns text, icons, cards, the
  widget and the Horus logo to dark ink, with dark status-bar icons.
- **Version** shown in Settings.
