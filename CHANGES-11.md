# Covelit for Android 11.0 (Phase 11 QA fixes)

Needs the Phase 11 Apps Script (it uses the new `todo_batch` action).

- **Reliable To-Do sync:** ticks, deletes, adds and priority changes wait in one queue and go out together after
  half a second as one `todo_batch`. A server answer that is older than your queued changes never overwrites them,
  tasks are merged by id (no duplicates), and a retried add is saved once. Offline changes wait and sync later.
- **Faster:** while the app is open it checks To-Do and team status every 15 s; a teammate's Available / Busy /
  Away arrives by push right away.
- **Accounts:** signing in as someone else clears the previous person's tasks, pokes and sync jobs. Your PC sync
  Web app URL and phone secret are kept for you (encrypted, per person) when you sign out and back in; other
  accounts never see them. An admin turning your access off deletes them.
- **Team URL fallback:** leave the personal Web app URL empty and Covelit uses the Team Web app URL.
- "Something went wrong: Job was cancelled" no longer shows.
- **Widget:** the count, the High / Med / Low bar and the rows come from the same list; "Synced" shows the last
  successful sync; a tick updates at once, then syncs. Pokes for you show as a stacked row (tap opens Team).
- **Pokes:** the app's badge shows every poke as stacked pictures, highest level in front; earlier poke
  notifications stay grouped instead of being replaced.
- **Themes:** Blue Mountains, Yellow Flower, Techie and Minimal B&W added, in the app and on the widget.
- **Branding:** "powered by Horus Media" with the Horus logo in the footers, the logo on the sign-in cover and the
  Android 12+ splash. The real Horus logo is in, white on every theme (it switches to dark on a light background).

Checked here: full Kotlin compile against Android 14 classes (0 errors), every resource reference resolved,
44 unit checks pass. Build the APK in Android Studio as before.
