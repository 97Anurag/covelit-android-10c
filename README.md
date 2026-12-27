# Covelit for Android (Phase 10C)

The Covelit app and home-screen widget for the Horus Media team. Everyone signs in with their
work email and 6-digit PIN (set by the admin in the Team Directory).

- **Top bar:** tap the **Covelit logo** for the menu. **Hello [name]**. When someone pokes you, their
  picture shows on the right with a green, amber or red ring; tap it to open **Team**.
- **Home:** your **To-Do** (drag the ≡ handle to reorder) › **Calendar & Meets** (today's meetings from
  your phone's calendar, with **Join** for Meet, Zoom and Teams links) › **Incentive Tracker**
  (tap the card for Campaigns, or **Open Sheet**).
- **Menu (swipe from the left edge or tap the logo):** your visiting card with the team cover, your
  picture (tap it to change it: pick, drag and pinch, done), name, designation and copy buttons
  for the business email, your personal email and phone. **Available / Away** with **Covered by**,
  a mini Incentive Tracker, and Home, Campaigns, Team, Quick Links, Clips, Shelf and Settings.
- **Campaigns:** **+ Add campaign** (name, creator, profile link, deliverable, platform,
  Paid/Barter/FOC, amount). Tap a row to open it (one at a time). PAN and invoice show only on
  **Paid** rows; others say "No invoice required".
- **Team:** everyone's picture, designation and status. **Poke** cycles **Low** (green) › **Mid**
  (amber) › **High** (red) › off; only the level you stop on is sent, about a second later.
  Pokes for you have a coloured ring and **Clear**.
- **Settings:** the same five themes as Covelit PC, poke alerts, sync, sign out, and
  **Advanced (admin)** for the team URL and personal sync.

**Poke alerts:** Low arrives silently, Mid rings, High pops up. While you are **Away**, Mid and High
arrive silently too. Tap an alert to open Team, or **Clear** it from the alert.

**Your own lists:** To-Do, Clips and Links work on the phone right away. Add **personal sync**
(your own Covelit Sync Web app URL and phone secret, under Advanced) to share them, and the Shelf,
with Covelit on your PC through your own Google Drive.

**On the widget:**
- **Top line:** this month's deliverables counter, for example 12 / 18 delivered.
- **Red / Yellow / Green bar:** your unfinished High, Medium and Low tasks.
- **Next meeting and availability:** the next meeting comes from Covelit on your PC (it saves
  `CovelitSync/calendar.json`), so keep Covelit running on your PC with a calendar added.
- **Task list:** tap a task to mark it done.
- **↻** refreshes. The widget also refreshes by itself about every 30 minutes and after every change.
- **+ Add task:** type a task, pick High, Medium or Low, then tap **Add task**.
  You can also tap **Save to Clips** to save what you typed as a note instead.
- **Clipboard button (Save Clip):** saves whatever you last copied (for example an Instagram link) to Clips.
- **Grid button:** opens your POC Sheet.
- **Folder button:** opens the app on the Shelf.
- **Mic button:** speak a task, pick a priority, then tap **Add task**.

**Share › Covelit** from any app: a link or text goes to Clips, a file goes to the Shelf.

**Save Clip tile:** pull down Quick Settings twice, tap the pencil (Edit), and drag **Save Clip** into
your tiles. One tap saves what you last copied to Clips.

---

## Step 1: Add two secrets to GitHub (once, admin, 3 minutes)

In your GitHub repository: **Settings › Secrets and variables › Actions › New repository secret**.

1. **GOOGLE_SERVICES_JSON:** open `app/google-services.json` from this zip in Notepad, copy all of
   it and paste it as the value. This turns on poke alerts. It is never committed to the repository.
2. **COVELIT_SCRIPT_URL:** your team Web app URL (ends with `/exec`, from the Phase 10A script's
   **Deploy › Manage deployments**). It is built into the app so nobody has to paste it.
   Without it, each person opens **Advanced (admin)** on the sign-in screen once and pastes it.

## Step 2: Build the APK in the cloud (about 10 minutes, free, no Android Studio)

1. Unzip **Covelit-android-phase-10C.zip**. You get a folder named **Covelit-android**.
2. Go to https://github.com, open your `covelit-android` repository (or make a new **Private** one).
3. Click **Add file › Upload files**.
4. Open the **Covelit-android** folder and drag everything inside it (including `.github`) onto the
   page, **except `app/google-services.json`**: GitHub's web upload ignores `.gitignore`, so delete
   that one file from the list before you commit, or move it out of the folder first. The secret
   from Step 1 replaces it. Then click **Commit changes**.
5. Click **Actions › Build Covelit APK**. It runs by itself (or click **Run workflow**). After the
   green tick, open the run, scroll to **Artifacts** and download **Covelit-widget**.

If the run shows a red cross, copy the red error lines and send them to me.

## Step 3: Install it on your phone

1. Put **Covelit-widget.apk** on your phone (Google Drive or USB) and tap it.
2. If Android asks, allow **Install unknown apps**, then tap **Install** (or **Update**).
3. If Play Protect warns, tap **More details › Install anyway**. That's normal for your own build.

## Step 4: Sign in

1. Open **Covelit**, type your work email and 6-digit PIN, tap **Sign in**.
2. Allow notifications when asked (poke alerts). Tap **Show my meetings** on Home to allow the calendar.
3. Add the widget from **Settings › Add the widget to your home screen**.

If the admin turns your account off, the app removes its copy of your data and returns to sign-in.

**Building on a PC with Android Studio instead:** `app/google-services.json` is already in place
(and kept out of git by `.gitignore`). Add `covelitScriptUrl=https://script.google.com/.../exec`
to `gradle.properties` in your user folder, or leave it out and paste the URL at sign-in.

## Troubleshooting

| What you see | What to do |
|---|---|
| "Unknown action" | The team script must be the Phase 10A one, deployed as a **New version**. |
| "That email or PIN didn't match" | Check the email, or ask the admin to reset your PIN in the Team Directory. |
| "Too many tries" | Wait 15 minutes, then sign in again. |
| No poke alerts | Settings shows why. Check the GOOGLE_SERVICES_JSON secret (Step 1), allow notifications, and in Android Settings › Apps › Covelit › Notifications keep the Pokes channels on. |
| "Personal sync needs your own Covelit Sync script" | Personal lists use the owner secret of your own script. Put your own script's URL and secret under Advanced, or leave both empty to keep lists on the phone. |
| Campaigns says to put the Sheet ID in the script | Fill in `POC_SHEET_ID` and `ACCOUNTS_SHEET_ID` at the top of the script, run `setupSheets` once, then deploy a New version. |
| "Update Covelit on your PC to Phase 8…" | Run Covelit Phase 8 on your PC once with Google Drive Sync on. It creates `clips.json`, `shelf.json` and the `shelf` folder. |
| "File exceeds 15 MB phone limit" | Phone uploads can be up to 15 MB. Put bigger files on the Shelf from your PC. |
| A file opens in Google Drive instead of an app | Files over 15 MB open in Google Drive, which is normal. |
| "Google sent a sign-in page…" | In Manage deployments, set **Who has access** to **Anyone**, then deploy a New version. |
| "Wrong secret" | Personal sync: copy the secret again from Covelit PC Settings and paste it under Advanced. |
| "Open Covelit on your PC…" | Open Covelit on your PC with Google Drive Sync on. It creates the files. |
| The mic opens nothing | Install or update the **Google** app, which does voice typing on most phones. You can also use the mic on your keyboard in the Add box. |
| The clipboard button says "Nothing to send" | Copy a link or some text first, then tap it again. |
| The widget looks old | Tap **↻**. Some phones pause background apps: in Android Settings › Apps › Covelit › Battery, choose **Unrestricted**. |
| "App not installed" when updating | Uninstall the old Covelit app first, then install the new APK. Your list is safe in Google Drive. |

## What's in this project

Kotlin, Android 8.0 or newer. `app/src/main/java/app/covelit/`:
`LoginActivity` (email + PIN), `Session` (sign-in, push registration, sign-out and the DEACTIVATED wipe),
`Crypto` (session token encrypted with a keystore key), `CovelitApi` (team calls with the token,
personal calls with the secret), `Sync` (ordered queues, retried when offline), `TeamSync` + `Team`
(team status, pokes), `MainActivity` (top bar, menu, Home, Campaigns, Team, Links, Clips, Shelf, Settings),
`Avatars` (picture cache by employee ID + URL, initials), `CropActivity` (round crop, pinch and drag),
`Push` + `Notifications` (Firebase and the three poke channels), `Meetings` (phone calendar),
`Themes` (the PC themes), `CovelitWidget` + `WidgetListService` (the widget), `QuickAddActivity`,
`PasteActivity`. The build file is `.github/workflows/build-apk.yml`.
