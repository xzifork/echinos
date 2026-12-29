Draft — not approved

# Automatic updates

Numbers in brackets are the drawings in `automatic-updates/`, light and dark; `font-200` shows 200 % font size.

## What changes for the owner

- **Checking**: when the app is opened, at most once a day, it asks GitHub whether a newer release exists. Without internet, or when nothing is new, nothing shows.
- **The update button**, one of three designs:

| Design | For | Against |
|---|---|---|
| **Card above the list (1), recommended** | Says what it is, the version and the size before any mobile data is used; looks like the "Update Google Play services" card | Takes the height of one receipt until the update is installed |
| Dot on ⋮, "Update to 0.4.0" in its menu (2) | Takes no room | Easy to miss, so others stay on old versions; one more tap |
| "Update" beside the search field (3) | One tap, takes no room from the list | Beside the receipts it can be read as "refresh"; no version or size; the search text is cut at 200 % font size |

- **Updating**: "Update" downloads the release that matches the installed one (standard or no-google-play), with progress and Cancel (4). Then Android's own screens follow: "Do you want to update this app?", then "App installed." with "Open". The first time, Android also asks to allow installs from Receipt Vault.
- **Failed download (5)**: a message with OK; the button stays.
- **"Receipts can't be opened"**: this screen says to install the newest build. When there is one, it gets the "Update" button too (6).
- **Not included**: updating without a tap, notifications, checks while the app is closed, what's new in the version.
- The version that brings this is the last one to install by hand.

Two choices beside the design:

- **Check by itself or ask first**: recommended is by itself, without a question or a setting, and the README and the release notes say so. The other way asks once (7), which also needs a place in the app to change the answer.
- **How the installation ends**: recommended are Android's own screens, because "Open" leads straight back into the app. On Android 12 and later the app could skip Android's question, but then it closes by itself and has to be opened again by hand.

## Facts checked

- **GitHub**: the latest release is readable by everyone and names each APK with its size and SHA-256; pre-releases never count as the latest. 60 requests an hour are allowed per IP address, which phones on mobile data may share; a refused check is tried again at a later opening. Not checked: the limit in practice, because requests from this session are signed in.
- **Android's screens**, in the source code of Android 11 and 16: an APK handed over as a file ends with "App installed." and "Open"; an install session of the app's own ends without them. Phone makers may change these screens. On Android 11 the app is closed when the user first allows installs, so the finished download has to survive that; newer versions no longer do this.
- **Other apps**: Mihon checks by itself; NewPipe asks first. Signal skips Android's question where it can and shows a notification at the end. F-Droid counts a check without the user's permission as tracking; that matters only if the app is ever offered there. Google Play forbids apps that update themselves, so a version for Google Play would have to leave this out.
- **Google's libraries**: until now the missing permission guaranteed that they send nothing. Two of them contain code that connects to the internet: the telemetry sender, which the app already unregisters, and the ML Kit model downloader, which it does not use.
- **Android developer verification**: from the worldwide rollout in 2027, updates of an app that is not registered fail, unless the user has switched on Android's "advanced flow" or uses a computer. From then on the button works for most people only if the app is registered.

## Data safety

- **Never an uninstall**: the app never asks for one, and a message about an update that cannot be installed says "Don't uninstall the app. That deletes all receipts."
- **Never a wrong APK**: before Android gets the file, the app checks its SHA-256 against GitHub's, and that it has this app's id, the same signing certificate and a higher `versionCode`. Android itself refuses another certificate over the installed app.
- **A failed or interrupted update changes nothing**: the download goes to a file of its own in the app's cache, apart from receipts, database and scans, and is used only when complete and checked. Android replaces the app only when the whole installation succeeds.
- **Nothing is cut off**: installing closes the app, so "Update" is off while a receipt is being saved or an export or import runs, and none of these can start while the update runs. An installation starts only after a tap, with the app on the screen.
- **Database**: no change. The safety copy before a database upgrade runs at the first opening, as after an update by hand.
- **The way out of a broken version**: the check and the button need no database, so they also work on "Receipts can't be opened".
- **Nothing about receipts is sent**: GitHub sees the IP address and the name of the app. A network security configuration trusts only GitHub's hosts, so a library cannot make a normal secure connection anywhere else, and unencrypted connections stay off. Permissions added: `INTERNET` and `REQUEST_INSTALL_PACKAGES`, nothing else.
- **The old way stays**: if the check or the download ever stops working, a release can still be installed by hand from the download page.

## Tests

- Check: newer, same and older version; no internet, refused and broken answers; once a day; never in a process without the app's screen.
- The right APK for each build. The names in `release.yml` match those the app looks for, because a renamed file would cut installed apps off from updates.
- Download: complete, cancelled, cut off, wrong checksum, no space; continuing after Android 11 closed the app; the file is deleted once the update is installed.
- Refused before Android sees it: another app id, another certificate, the same or a lower `versionCode`.
- Off while saving, exporting and importing; receipts, database and `filesDir` are unchanged after every failure.
- `ManifestPermissionsTest` and the checks in `android-ci.yml` and `release.yml` allow exactly the two new permissions; the network configuration trusts only GitHub's hosts.
- Screenshots, light and dark, also at 200 % font size: the button, the download, each failure, "Receipts can't be opened" with the button.

## Manual test on device

A release cannot update "Receipt Vault Debug", because that is a separate app. For this test the coordinator publishes a public pre-release `update-test` with a later CI build of the branch and deletes it afterwards. Only the debug app looks there; the real app never sees it.

1. Install the linked build over "Receipt Vault Debug" and open it. Tap "Update", and at Android's question tap "Cancel". The app works as before, and the button is still there.
2. Tap "Update" again, let Android install it and tap "Open". The button is gone; the list and the trash still hold the receipts, and an image opens.

The real app updates through the button for the first time with the release after the one that brings it.
