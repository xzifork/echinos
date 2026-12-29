Draft — not approved

# Automatic updates

Numbers in brackets are the drawings in `automatic-updates/`, light and dark; the empty list and the largest font size only light.

## What changes for the owner

- **Checking**: when the app is opened, at most every 6 hours, it asks GitHub by itself whether a newer release exists; no question, no setting. Coming back from another app counts as opening it; coming back from a receipt, the scanner or Photos does not. Without internet, or when nothing is new, nothing shows.
- **The card (01)** stands above the list, also an empty one: "Update available", "Version 0.5.0 · 33 MB", **Update**, **×**. It is there at every opening until the update or ×; after × it does not come back for that version. If a check finds an update while the list is on screen, only the dot and the menu entry appear, and the card comes at the next opening, so nothing moves under a finger. The Google Play services card goes first.
- **The dot on ⋮ (02)** goes once the menu was opened and comes back only for a newer version. TalkBack reads "More options, update available".
- **The last entry in ⋮ (03, 04)** always follows the card, and brings a closed one back:

| State | Entry | Tap |
|---|---|---|
| Nothing known | Check for updates | checks |
| Found, or download failed | **Update** / 0.5.0 · 33 MB, in the accent colour | downloads |
| Downloading | Downloading update / 12 MB of 33 MB | only closes the menu |
| Waiting | Waiting for internet / 12 MB of 33 MB | only closes the menu |
| Ready | **Install update** / 0.5.0, in the accent colour | Android's question |

- **Checking by hand (05)** ends with the card, "You have the newest version", or "Couldn't check for updates".
- **First update (06)**: a question leads to the switch in Android's settings. Back with it on, the download starts.
- **Download (07)**: Android downloads the update, not the app, so the phone can be put away at once. It goes on when the app is closed or removed from Recents and after a restart, and waits when there is no internet ("Waiting for internet"). Meanwhile the card shows the progress and **Cancel**, and Android shows its own notification, also with **Cancel**; a tap on it opens the app. The notification goes when the download ends; at the next opening the card says "Ready to install".
- **Install (08, 09)**: only after a tap on **Install**, today or another day. Android asks "Do you want to update this app?" and ends with "App installed." and **Open**. **Install**, also in ⋮, is off while a receipt is being saved or an export or import runs, because installing closes the app.
- **Failures** show in the card and change nothing:

| What happened | Card |
|---|---|
| Back from Android on the old version (10); Android does not say whether it was a Cancel | "Not updated": "Don't uninstall the app. That deletes all receipts.", **Install** |
| No internet at the tap on Update (11) | "Update not downloaded": "Check the internet connection, then try again.", **Try again** |
| GitHub problem or wrong file (11) | "Update not downloaded": "Try again later. Report code update-file if it stays." |
| Storage full (11) | "Not enough space": "Free 40 MB, then try again.", **Try again** |

- **"Receipts can't be opened" (12) and an import refused because the file is newer (13)** check by themselves; meanwhile the button is off. On the first, download and installation run on the same screen; on the second, **Update** leads to the list with the card.

| | Receipts can't be opened | Import failed, newer file |
|---|---|---|
| Not checked | "Update the app. If that doesn't help, report code db-unusable." **Check for updates** | "It was made by a newer version. Update the app, then import again." **OK** · **Check for updates** |
| Update found | "Version 0.5.0 (33 MB) may fix it. If it doesn't, report code db-unusable." **Update** | "It was made by a newer version. Update to 0.5.0 (33 MB), then import again." **OK** · **Update** |
| Nothing newer | "You have the newest version. Report code db-unusable." | "It was made by a newer version. You have the newest one available." **OK** |

  "Close and reopen the app…" changes only when an update is found: "Close and reopen the app. If that doesn't help, update to 0.5.0 (33 MB)." **Update** · **Close app**. "Free 15 MB, then close and reopen the app." stays.
- **The scan hint (14)** loses "Receipt Vault stays offline."
- **Not included**: "What's new", checks while the app is closed, a notification that a new version exists or that the download is done.

### Known limits

- The version that brings this has to be installed by hand once.
- Checks that always fail are noticed only by checking by hand.
- Google's developer verification is not decided now: once it applies in a country, updates of an unregistered app fail unless the user turns on Android's "advanced flow".
- Samsung's Auto Blocker, on by default on newer Samsung phones, blocks updates from outside the stores until the user turns it off.

## Who downloads: a choice for the owner

| | Without the app | Notification | Permissions besides `INTERNET` |
|---|---|---|---|
| **Android's download service (`DownloadManager`), recommended** | Yes, also after a restart; continues where it stopped | Android's own, without asking the user | None |
| The same, hidden | Yes, but Android may put it off, because only a visible download runs with priority | None | `DOWNLOAD_WITHOUT_NOTIFICATION` |
| The app, as a background job (WorkManager) | Usually; Android may put it off, or stop it after 10 minutes | None | `ACCESS_NETWORK_STATE` |
| The app, as a job started by the user | Yes, from Android 14 on; Android 11 to 13 need a second way | The app's own; Android asks the user to allow it | `RUN_USER_INITIATED_JOBS`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, and those of the second way |

The first needs the least code and the fewest permissions, and Android shows openly that something is being downloaded.

## Facts checked

- **Android's download service**, in the source code of Android 11 and 16: it needs only `INTERNET`; the notification is its own; a visible download runs with the priority of a foreground service; downloads are scheduled again after a restart; it follows the app's network security configuration; without a chosen folder the file stays in the service's own cache, not in the shared storage, and Android may delete it when space is short (then the card offers **Update** again). A tap on the notification is passed to the app, which may then open.
- **Signal's** website APK is downloaded the same way, but hidden and only over Wi-Fi.
- **GitHub**, tried with release 0.3.0: the latest release is readable by everyone and names each APK with its size and SHA-256; a cut-off download can continue; pre-releases never count as the latest. 60 requests an hour are allowed per IP address, which phones on mobile data may share.
- **Android's installer**: read in the source code of Android 11 and 16. Android 11 closes the app when the permission is given, so the app remembers to start the download.
- **Google Play** forbids apps that update themselves, so a version for Google Play would have to leave this out.
- **Google's libraries**: two contain code that connects to the internet: the telemetry sender, which the app already unregisters, and the ML Kit model downloader, which it does not use. Until now the missing permission stopped both.
- **Not tried on a phone**: any of this. Phone makers may change the download service, its notification and the installer.

## Data safety

- **Never a wrong APK**: the finished download is first copied into the app's cache. Before Android's installer gets that copy, the app checks its SHA-256 against GitHub's, this app's id, the same signing certificate and a higher `versionCode`. Android itself refuses another certificate over the installed app.
- **No way around these checks**: Android's "Download complete" notification stays off, because a tap on it would hand the unchecked file to the installer.
- **Never a withdrawn release**: "Update" asks GitHub again before it downloads, and a downloaded file is dropped when a check no longer finds its release.
- **Never an uninstall**: the app never asks for one, and "Not updated" warns against it.
- **A failed or interrupted update changes nothing**: Android replaces the app only when the whole installation succeeds.
- **The APK stays apart**: a folder of its own in the app's cache, handed to Android read-only by a provider that serves only this folder, never by `ReceiptShareProvider`. After the update, the download and the copy are deleted before the database is opened, so the safety copy has the space.
- **Installing closes the app**, hence "Install" is off during a save, export or import. One gap stays, as with an update by hand: someone leaves Android's question open, starts an export in the app and then confirms the question.
- **Nothing runs unseen**: Android downloads, but only the app's screen checks, copies and starts the installation. The tap on the notification only opens the screen; it opens no database in the background (rule 6).
- **Database**: no change. The check and the card need no database.
- **Nothing about receipts is sent**: GitHub sees the IP address and the name of the app. A network security configuration trusts only `github.com` and `githubusercontent.com` with all their subdomains, for the check and for the download. If GitHub's download host ever moves elsewhere, the download fails and a release can still be installed by hand from the release page.

## Rules, docs and texts that change

The wording of the rules, `CLAUDE.md` and `README.md` is proposed to the owner separately and needs approval.

- `docs/CONSTRAINTS.md`, rules 1 and 2: `INTERNET` and `REQUEST_INSTALL_PACKAGES`, for updates only, and the APK held by Android's download service. `ACCESS_NETWORK_STATE` and every other permission stay forbidden. Rule 6 stays as it is.
- `CLAUDE.md`, "Project in one sentence"; `README.md`, the introduction and "Download and install", which say that the app checks by itself; `docs/DECISIONS.md`; `docs/IDEAS.md`: this idea goes, and other ideas that name the no-network rule are adjusted.
- `ManifestPermissionsTest` and the permission checks in `android-ci.yml` and `release.yml`.

## Tests

- Check: newer, same, older and withdrawn versions; refused and broken answers; every 6 hours, by hand, and every time on the two screens without the list; never without the app's screen.
- Card, dot and ⋮ in every state: after ×, after the menu was opened, at the next opening, for a newer version, with the Google Play services card.
- The right APK for each build; the names in `release.yml` match those the app looks for, because a renamed file would cut installed apps off from updates.
- Download: running, waiting, complete, cancelled in the app and in the notification, failed, file deleted by Android, no space, download service turned off; each also when the app was closed meanwhile.
- Refused: a damaged file, another app id, another certificate, the same or a lower `versionCode`.
- "Install" off while saving, exporting and importing; receipts, database and `filesDir` unchanged after every failure; download and copy are gone before the database opens; the provider serves nothing else; a tap on the notification opens no database in the background.
- Exactly the two new permissions; only GitHub's hosts are trusted.
- Screenshots, light and dark, also at 200 % font size: every state of the card, the menu, the dialogs, the empty list and the two screens without the list.

## Manual test on device

A release cannot update "Receipt Vault Debug", because that is a separate app. The debug app therefore looks at the pre-release `update-test`, which holds a later CI build of the branch. Only the address and the file name differ from the real app; both compare the number in the file's name with their own version (0.4.0 with 0.3.0, run 812 with run 800). The pre-release is public, the real app never sees it, and it is deleted after the test.

1. Install the linked build over "Receipt Vault Debug" and open it: a dot appears on ⋮. Leave the app and open it again: the card is there.
2. Tap "Update" and allow it in Android's settings. As soon as the download starts, turn on airplane mode: the card says "Waiting for internet". Remove the app from Recents and turn airplane mode off: the download goes on in the notification. Tap the notification: the app opens.
3. When the card says "Ready to install", tap "Install", then "Cancel" at Android's question: the card says "Not updated". Tap "Install" again, update and tap "Open": the card is gone, the list and the trash still hold the receipts, and an image opens.

It is not checked whether a cloud session can create the pre-release. If it cannot, and the owner does not create it in the browser, the test is only: install the linked build over the previous one and open it; no card shows, and the receipts are there. The button is then first tried with two real releases in a row, the first installed by hand.
