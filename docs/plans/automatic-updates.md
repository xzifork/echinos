# Automatic updates

Numbers in brackets are the drawings in `automatic-updates/`, light and dark; the empty list and the largest font size only light. Where a drawing and the text differ, the text counts.

## What changes for the owner

- **Checking**: when the app comes to the screen and the last successful check is at least 6 hours old, it asks GitHub by itself whether a newer release exists; no question, no setting. Without internet, or when nothing is new, nothing shows.
- **The card (01)** stands above the list, also an empty one: "Update available", "Version 0.5.0 · 33 MB", **Update**, **×**. It is there at every opening, from the list's first moment, until the update or ×; after × on "Update available" it does not come back for that version. × on any later state lasts until the next opening. During a search the card is hidden. While the Google Play services card shows, an update that is only available has just the dot and the menu entry, except after a tap on "Check for updates"; a download the user started, and its result, always show their card.
- **An opening** is when the user opens the app or comes back to it, not when they return from something the app itself opened: the scanner, Photos, the save and open screens, the share sheet, a web page, Android's settings or its installer. If a check finds an update later than that, only the dot and the menu entry appear, and the card comes at the next opening, so nothing moves under a finger. If Android closed the app meanwhile, the list is new anyway, and the card is there.
- **The dot on ⋮ (02)** goes once the menu was opened and comes back only for a newer version. TalkBack reads "More options, update available".
- **The last entry in ⋮ (03, 04)** always follows the card, and brings a closed one back:

| State | Entry | Tap |
|---|---|---|
| Nothing known | Check for updates | checks |
| Found, download failed, or not enough space | **Update** / 0.5.0 · 33 MB, in the accent colour | downloads |
| Downloading, or waiting | Downloading update, or Waiting for internet / 12 MB of 33 MB, in a readable grey | off |
| Ready, or not updated | **Install update** / 0.5.0, in the accent colour | installs |

- **Checking by hand (05)** ends with the card, "You have the newest version", or "Couldn't check for updates".
- **First update (06)**: a question leads to Android's settings, "Allow it in Android's settings, then come back." (a switch there, since Android 17 "Always allow"). Back with it allowed, the download starts; otherwise the question is still there.
- **Download (07)**: Android downloads the update, not the app, so the phone can be put away at once. It goes on when the app is closed or removed from Recents and after a restart.
  - The card says "Downloading update" with the progress, or "Waiting for internet" while there is none, and has **Cancel** instead of ×. Until the first bytes arrive it shows no numbers; at the end it stays full until the file is checked, a moment.
  - While data arrives, Android shows its own notification, also with **Cancel**; a tap on it opens the app. After either **Cancel** the card says "Update available".
  - When it is done, the card says "Ready to install", with **Install** and **×**; if the app was closed, at the next opening.
- **Install (08, 09)**: only after a tap on **Install**, today or another day. The app first asks GitHub for a few seconds whether this is still the newest version; meanwhile the button is off and the card's line moves. If a newer one exists, the card offers that one; if the version was withdrawn, the card goes and the app says "You have the newest version". Then Android asks "Do you want to update this app?" and ends with "App installed." and **Open** (other words on some versions). **Install**, also in ⋮, is off while a receipt is being saved or an export or import runs, because installing closes the app.
- **Failures** show in the card and change nothing. At the next opening a failed download is "Update available" again, and "Not updated" is "Ready to install" again.

| What happened | Card |
|---|---|
| Back from Android on the old version (10); Android does not say whether it was a Cancel | "Not updated": "Don't uninstall the app. That deletes all receipts.", **Install**, × |
| No internet at the tap on Update (11) | "Couldn't download the update": "Check the internet connection, then try again.", **Try again**, × |
| GitHub problem (11) | "Couldn't download the update": "Try again later.", × |
| Wrong file (11) | "Couldn't download the update": "Try again later. If it keeps happening, report code update-file.", × |
| Not enough space (11) | "Not enough space": "Free 40 MB, then try again.", **Try again**, × |

- **"Receipts can't be opened" (12) and an import refused because the file is newer (13)** check by themselves; meanwhile the button is off and says "Checking for updates…", or "Checking…" beside **OK**. If that check fails, the screen stays at "Not checked"; if a check by hand fails, the dialog "Couldn't check for updates" says so. On the first, download and installation run on the same screen, with the same texts and buttons as the card, and the wait after **Install** as a spinner in the button; on the second, **Update** closes the result, shows the list and starts the download in the card.

| | Receipts can't be opened | Import failed, newer file |
|---|---|---|
| Not checked | "Update the app. If that doesn't help, report code db-unusable." **Check for updates** | "The file was made by a newer version. Update the app, then import again." **OK** · **Check for updates** |
| Update found | "Version 0.5.0 (33 MB) may fix it. If it doesn't, report code db-unusable." **Update** | "The file was made by a newer version. Update to 0.5.0 (33 MB), then import again." **OK** · **Update** |
| Nothing newer | "You have the newest version. Report code db-unusable." | "The file was made by a newer version. No update is available yet." **OK** |

- **"Close and reopen the app…"** changes only once an update is found: "Close and reopen the app. If that doesn't help, update to 0.5.0 (33 MB)." From then on **Close app** stays on the right in every state, and the update's button is on the left: **Update**, **Cancel**, **Try again** or **Install**. The accent colour is on **Close app**, and on **Install** once the update is ready or was not installed. "Free 15 MB, then close and reopen the app." stays as it is.
- **Taps are ignored for a moment** after each change of the card, also on the list when it moves, as in the app's dialogs.
- **Largest font (01, 03, 10, 11)**: the button goes below the text and the icon stands at the top, also in the Google Play services card, which gets the same layout. TalkBack reads × as "Dismiss" and announces "Ready to install", "Not updated" and every failure.
- **The scan hint (14)** loses "Echinos stays offline."
- **Not included**: "What's new", checks while the app is closed, a notification that a new version exists or that the download is done.

### Known limits

- The version that brings this has to be installed by hand once.
- Checks that always fail are noticed only by checking by hand. From mainland China GitHub can be slow or out of reach.
- Google's developer verification is not decided now: once it applies in a country, updates of an unregistered app fail unless the user turns on Android's "advanced flow".
- Google Play Protect may add a screen of its own, for example to scan the app before it is installed.
- Samsung's Auto Blocker, on by default on newer Samsung phones, blocks updates from outside the stores until the user turns it off.
- App stores: Google Play forbids apps that update themselves. F-Droid allows it only if the user turns it on after an explanation that it bypasses F-Droid's checks. A version for either would have to leave this out or change it.

## Who downloads: the first way, approved

| | Without the app | Notification | Permissions besides `INTERNET` |
|---|---|---|---|
| **Android's download service (`DownloadManager`)** | Yes, also after a restart; continues where it stopped | Android's own, without asking the user | None |
| The same, hidden | Yes, but Android may put it off, because only a visible download runs with priority | None | `DOWNLOAD_WITHOUT_NOTIFICATION` |
| The app, as a background job (WorkManager) | Usually; Android may put it off, or stop it after 10 minutes | None | `ACCESS_NETWORK_STATE` |
| The app, as a job started by the user | Yes, from Android 14 on; Android 11 to 13 need a second way | The app's own; Android asks the user to allow it | `RUN_USER_INITIATED_JOBS`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, and those of the second way |

The first needs the least code and the fewest permissions, and Android shows openly that something is being downloaded.

## Facts checked

- **Android's download service**, in the source code of Android 11 and 16:
  - It needs only `INTERNET`, follows the app's network security configuration, and schedules downloads again after a restart. A visible download runs with the priority of a foreground service.
  - The notification is its own and shows only while data arrives. When the connection breaks, or after a server error, the service waits and tries again by itself; it does not always say which of the two it was, so the card says "Waiting for internet" for both.
  - Without a chosen folder the file stays in the service's own cache, not in the shared storage. Android deletes it about a week after the download, or earlier when space is short; then the card offers **Update** again.
  - The app may read the finished file and pass this right on to Android's installer (`getUriForDownloadedFile`), also after a restart, so it needs neither a copy nor a provider of its own.
- **Android's installer**, in the same source code: it copies the file before it asks, twice on Android 11 and once on Android 16. Android 11 closes the app when the permission is given, so the app remembers to start the download.
- **`release.yml`** publishes an APK only after checking its id, `versionCode`, version name and certificate.
- **GitHub**, tried with release 0.3.0: the latest release is readable by everyone and names each APK with its size and SHA-256; a cut-off download can continue; pre-releases never count as the latest. 60 requests an hour are allowed per IP address, which phones on mobile data may share.
- **Signal's** website APK is downloaded the same way, but hidden and only over Wi-Fi.
- **Google's libraries**: two contain code that connects to the internet: the telemetry sender, which the app already unregisters, and the ML Kit model downloader, which it does not use. Until now the missing permission stopped both.
- **Tried in emulators**, Android 11, 14 and 17, with the release app and a stand-in for GitHub: the whole way with receipts kept, also after a restart; lost internet, a changed file, another key, a refused installer, the app ended by Android. After lost internet the download goes on by itself with the rest of the file, within about a minute.
- **Not tried on a phone**: any of this. Phone makers may change the download service, its notification and the installer.

## Data safety

- **Never a wrong APK**: the app compares the finished file's SHA-256 with GitHub's before it offers **Install**, so it is exactly the file `release.yml` checked. Android itself refuses another certificate or a lower `versionCode` over the installed app.
- **No way around this check**: Android's "Download complete" notification stays off, because a tap on it would hand the unchecked file to the installer.
- **Never knowingly a withdrawn release**: "Update" and "Install" both ask GitHub first, and a file that is no longer the newest release is dropped. "Install" goes ahead without an answer when GitHub cannot be reached or refuses to answer, for example after too many requests; the SHA-256 is checked all the same. When GitHub answers that nothing is published, it does not. What remains: a release withdrawn after the last successful check, installed while GitHub gives no answer.
- **Never an uninstall**: the app never asks for one, and "Not updated" warns against it.
- **A failed or interrupted update changes nothing**: Android replaces the app only when the whole installation succeeds.
- **Enough space from the start**: before the download the app checks for three times the APK's size in the space Android lets the download service use, for the download and the installer's copies, and says how much is missing.
- **Opening the receipts never waits for the update**: the old download is deleted in the background after the update. If that fails or takes long, the database opens all the same, and the next opening tries again.
- **Installing closes the app**, hence "Install" is off during a save, export or import. One gap stays, as with an update by hand: someone leaves Android's question open, starts an export in the app and then confirms the question.
- **Nothing runs unseen**: Android downloads, but only the app's screen checks the file and starts the installation. The tap on the notification only opens the screen; it opens no database in the background (rule 6).
- **Database**: no change. The check and the card need no database.
- **Nothing about receipts is sent**: GitHub sees the IP address and the name of the app. A network security configuration trusts only `github.com` and `githubusercontent.com` with all their subdomains, for the check and for the download. If GitHub's download host ever moves elsewhere, the download fails and a release can still be installed by hand from the release page.

## Rules, docs and texts that change

The rules, `CLAUDE.md` and the decisions are already changed on this branch.

- `docs/CONSTRAINTS.md`, rules 1 and 2: `INTERNET` and `REQUEST_INSTALL_PACKAGES`, for updates only. `ACCESS_NETWORK_STATE` and every other permission stay forbidden. Rule 6 stays as it is.
- `README.md`, the introduction and "Download and install", which say that the app checks by itself; `docs/DECISIONS.md`; `docs/IDEAS.md`: this idea goes, and other ideas that name the no-network rule are adjusted.
- `ManifestPermissionsTest` and the permission checks in `android-ci.yml` and `release.yml`.

## Tests

- Check: newer, same, older and withdrawn versions; refused and broken answers; 6 hours after the last successful check, by hand, and every time on the two screens without the list; never without the app's screen.
- Card, dot and ⋮ in every state: in the list's first frame at an opening, not after a return from anything the app opened, after ×, after the menu was opened, for a newer version, during a search, with the Google Play services card; taps right after a change do nothing.
- The right APK for each build; the names in `release.yml` match those the app looks for, because a renamed file would cut installed apps off from updates.
- Download: starting, running, waiting for internet, trying again after a server error, complete, cancelled in the app and in the notification, failed, file deleted by Android, too little space for the whole update, download service turned off; each also when the app was closed meanwhile.
- "Install": a damaged file is never offered; the newest, a newer and a withdrawn version; GitHub out of reach, slow or refusing to answer; the permission given, refused, and taken back later; off while saving, exporting and importing.
- The database opens, from the screen and from a save, while the cleanup fails or hangs, and the next opening tries again. Receipts, database and `filesDir` are unchanged after every failure; a tap on the notification opens no database in the background.
- Exactly the two new permissions; only GitHub's hosts are trusted.
- Screenshots, light and dark, also at 200 % font size: every state of the card, the menu, the dialogs, the empty list and the two screens without the list.

## Manual test on device

Only what the tests cannot show: this phone's own download service, settings and installer.

A release cannot update "Echinos Debug", because that is a separate app. The debug app therefore looks at the pre-release `update-test`, which holds a later CI build of the branch, and its card names the build: "Version run812 · 6 MB". Only the address and the file name differ from the real app; both compare the number in the file's name with their own version (0.4.0 with 0.3.0, run 812 with run 800). The pre-release is public, the real app never sees it, and it is deleted after the test.

1. Install the linked build over "Echinos Debug", open it, go to the home screen and open it again: the card "Update available" is there. Tap "Update" and allow it in Android's settings.
2. When the card says "Ready to install", tap "Install", update and tap "Open": the card is gone and the receipts are still there.

It is not checked whether a cloud session can create the pre-release. If it cannot, and the owner does not create it in the browser, nothing is tested now, and the button is first tried with two real releases in a row, the first installed by hand.
