Draft — not approved

# Automatic updates

Numbers in brackets are the drawings in `automatic-updates/`, light and dark; `font-200` shows 200 % font size.

## What changes for the owner

- **Checking**: when the app is opened, at most once a day, it asks GitHub whether a newer release exists. Without internet, or when nothing is new, nothing shows.
- **The card (1)** stands above the list, also an empty one, but not during a search. It appears only when the list comes to the screen, so the list never moves under a finger. The Google Play services card goes first; the two never show together.
- **First update (4)**: "Update" explains Android's permission and opens its settings page. The download starts only once it is given.
- **Download (5)**: runs in the card, with Cancel, and the app can be used meanwhile. It goes on while Android keeps the app running; if Android ends the app, the card shows "Update" again and the download starts from the beginning.
- **Install (6)**: only after a tap on "Install". Android asks "Do you want to update this app?" and ends with "App installed." and "Open". After "Cancel" there, the card still says "Ready to install". "Install" is off while a receipt is being saved or an export or import runs.
- **Failures** show in the card and change nothing:

| What happened | Card |
|---|---|
| No internet (7) | "Update failed": "Check the internet connection.", "Try again" |
| GitHub does not answer | "Update failed": "GitHub can't be reached. Try again later.", "Try again" |
| Download damaged | "Update failed": "The download was damaged.", "Try again" |
| Storage full | "Not enough space": "Free 40 MB, then try again.", "Try again" |
| The app's own checks refuse the file (8) | "Update can't be installed": "Don't uninstall the app. That deletes all receipts." |

- **"Receipts can't be opened" (9)**: when the database cannot be used, every opening checks, and the card shows if there is a newer version. If there is none, the screen only asks to report the code; if the check failed, it says to connect to the internet and open the app again. The two safety-copy states of this screen stay as they are.
- **Import refuses a file from a newer version**: the app checks at once, and the card shows back at the list, even if it was hidden.
- **Not included**: updating without a tap, notifications, checks while the app is closed.
- The version that brings this has to be installed by hand once. So does the repair of a version that crashes at the start.

## Choices for the owner

1. **Where the button is.** Recommended: the card (1), because it says what it is, the version and the size. Others: a dot on ⋮ with "Update to 0.4.0" in the menu (2), easy to miss; "Update" beside the search field (3), which can be read as "refresh". With both, the card shows after the tap.
2. **Check by itself or ask first.** Recommended: by itself, without a question or a setting; the README and the release notes say so. The other way asks once (10) and needs a place to change the answer.
3. **How the installation ends.** Recommended: Android's own screens, because "Open" leads back into the app. If Android refuses, its screen cannot say "Don't uninstall the app". The other way is an installation run by the app: it can show that sentence and can skip Android's question from Android 12 on, but the app closes at the end and has to be opened by hand.
4. **"What's new" in the card (1)**, which opens the release page in the browser. Recommended: yes; the notes are written for every release anyway.
5. **✕ on the card (1)**, which hides it until the next version. Recommended: yes, so nobody is nagged about an update they do not want.
6. **The app's version at the end of the ⋮ menu (11).** Recommended: yes, because someone who reports a problem needs it, and today it stands only in Android's settings.
7. **Google's developer verification.** The worldwide rollout begins in January 2027 with seven app stores and then extends to all sources over several months, without dates per country. After that, updates of an unregistered app fail. It does not hold up this work, but the button depends on it:

| | Needs | Users |
|---|---|---|
| **Full registration, recommended** if the app is for everyone | Government ID, proof of address, phone number, $25 | Nothing changes |
| Limited account | Name and address, no ID, free; can become a full one later | At most 50 devices, each authorized by its user |
| Not registering | Nothing | Each has to set up Android's "advanced flow", with a 24-hour wait, or use a computer |

## Facts checked

- **GitHub**: the latest release is readable by everyone and names each APK with its size and SHA-256; pre-releases never count as the latest. 60 requests an hour are allowed per IP address, which phones on mobile data may share; a refused check is tried again at a later opening. Not checked: the limit in practice.
- **Android's screens**: read in the source code of Android 11 and 16; phone makers may change them. Android 11 closes the app when the permission is given, one more reason to ask for it before the download.
- **Other apps**: Mihon checks by itself; NewPipe asks first. Google Play forbids apps that update themselves, so a version for Google Play would have to leave this out.
- **Google's libraries**: two contain code that connects to the internet: the telemetry sender, which the app already unregisters, and the ML Kit model downloader, which it does not use. Until now the missing permission stopped both.
- **Developer verification**: Google's post of 19 November 2026 (developer.android.com/blog/posts/android-developer-verification-2027), its FAQ and its account guides. The debug app is a package of its own and is affected too.

## Data safety

- **Never a wrong APK**: before Android gets the file, the app checks its SHA-256 against GitHub's, this app's id, the same signing certificate and a higher `versionCode`. Android itself refuses another certificate over the installed app.
- **Never a withdrawn release**: "Update" asks GitHub again before it downloads, and a downloaded file is dropped when a check no longer finds its release.
- **Never an uninstall**: the app never asks for one, and its own refusal warns against it. When Android refuses, the app cannot add that warning (choice 3).
- **A failed or interrupted update changes nothing**: Android replaces the app only when the whole installation succeeds.
- **The APK stays apart**: a folder of its own in the app's cache, handed to Android read-only by a provider that serves only this folder, never by `ReceiptShareProvider`. After the update it is deleted before the database is opened, so the safety copy has the space.
- **Installing closes the app**, hence "Install" is off during a save, export or import. One gap stays, as with an update by hand: someone leaves Android's question open, starts an export in the app and then confirms the question.
- **Database**: no change. The check and the card need no database.
- **Nothing about receipts is sent**: GitHub sees the IP address and the name of the app. A network security configuration trusts only `github.com` and `githubusercontent.com` with all their subdomains, so GitHub may rename its download host there. If it ever moves elsewhere, the download fails and a release can still be installed by hand from the release page.

## Rules, docs and texts that change

The wording of the rules, `CLAUDE.md` and `README.md` is proposed to the owner separately and needs approval.

- `docs/CONSTRAINTS.md`, rules 1 and 2: the network and `REQUEST_INSTALL_PACKAGES`, for updates only; no other permission.
- `CLAUDE.md`, "Project in one sentence"; `README.md`, the introduction and "Download and install"; `docs/DECISIONS.md`; `docs/IDEAS.md`: this idea goes, and other ideas that name the no-network rule are adjusted.
- `scan_hint_message` loses "Receipt Vault stays offline."; "newest build" on the error screen becomes "newest version".
- `ManifestPermissionsTest` and the permission checks in `android-ci.yml` and `release.yml`.

## Tests

- Check: newer, same, older and withdrawn versions; refused and broken answers; once a day, and every time on the error screen and after a refused import; never without the app's screen.
- The right APK for each build; the names in `release.yml` match those the app looks for, because a renamed file would cut installed apps off from updates.
- Download: complete, cancelled, cut off, damaged, no space, app ended; every failure text.
- Refused: another app id, another certificate, the same or a lower `versionCode`.
- "Install" off while saving, exporting and importing; receipts, database and `filesDir` unchanged after every failure; the APK is gone before the database opens; the provider serves nothing else.
- Exactly the two new permissions; only GitHub's hosts are trusted.
- Screenshots, light and dark, also at 200 % font size: every state of the card, the permission question, the empty list, every state of the error screen.

## Manual test on device

A release cannot update "Receipt Vault Debug", because that is a separate app. The debug app therefore looks at the pre-release `update-test`, which holds a later CI build of the branch. Only the address and the file name differ from the real app; both compare the number in the file's name with their own version (0.4.0 with 0.3.0, run 812 with run 800). The pre-release is public, the real app never sees it, and it is deleted after the test.

1. Install the linked build over "Receipt Vault Debug" and open it. Tap "Update", allow it in Android's settings, and scan a receipt while it downloads.
2. Tap "Install", then "Cancel" at Android's question: the card still says "Ready to install". Tap "Install" again, update and tap "Open": the card is gone, the list and the trash still hold the receipts, and an image opens.

It is not checked whether a cloud session can create the pre-release. If it cannot, and the owner does not create it in the browser, the test is only: install the linked build over the previous one and open it; no card shows, and the receipts are there. The button is then first tried with two real releases in a row, the first installed by hand.
