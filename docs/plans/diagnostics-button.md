Draft — not approved

# Diagnostics button

Comes after automatic updates, which brings the internet permission. Numbers in brackets are the drawings in `diagnostics-button/`, light and dark. The questions at the end are open; the text below follows the recommended answers.

## What changes for the owner

- **The user corrects the value as today**: Edit, type it, Save. Only then can the mistake be reported, because the report then holds the right value too. A value the app didn't find at all counts as well; a "?" value saved unchanged does not.
- **The button "Report mistake"** (question 2):

| | Where | For | Against |
|---|---|---|---|
| **1** (recommended) | Offered in the panel right after Save, until the receipt is closed: "The app read $171.02 · **Report mistake**". Later under the receipt's details (a tap on the panel) | Nobody has to look for it, and it comes when the right value is known | One more line after every correction |
| **2** | Only under the details | Quiet | Hardly anyone will find it |
| **3** | In a new ⋮ beside "Move to trash" | The usual place for rare actions | A menu for one entry, out of thumb reach |

- In 2 and 3 the button is always there; when nothing was corrected yet, it opens the editor first, and the question comes after Save.
- **The question (4)** shows what was wrong and what is sent: "The developer gets a picture of the whole receipt, also names and card digits on it, and deletes it after 90 days." **What is sent** opens a page with the full list; **Cancel**, **Send**. Nothing leaves the phone before Send.
- **After Send (5)**: "Sending report…" with Cancel, then "Report sent. Thank you.", or "Couldn't send the report": "Check the internet connection, then try again." When the receiving side is the problem: "Try again later." Nothing is sent later by itself.

| Sent | Never sent |
|---|---|
| A picture of every page, without the photo's hidden data (place, camera, time) | The note |
| The text the app read, and how sure it was of each line | Other receipts |
| The values found and the corrected ones | Name, e-mail address, or anything that identifies the user or phone |
| The day of the scan or photo, because the rules for the date use it | The exact time of the scan |
| Version of the app, of Android and of Google Play services, phone model, region | |

- **What the developer does with it**: agents fetch the reports when work on the reading starts, find the cause and fix it. The check that the mistake stays fixed uses invented text with the same mistake, never the real receipt.
- **Not included**: covering parts of the picture, a text field for a message, an answer to the user, reports of crashes.

### How the report gets to the developer (question 1)

| | Straight from the app (recommended) | By e-mail |
|---|---|---|
| For the user | One tap on Send | The mail app opens with everything filled in; the user sends it there. Needs a mail app that is set up |
| The developer learns | The receipt | The receipt and the user's e-mail address |
| Deleting after 90 days | By itself | By hand, in the mailbox; a copy stays in the user's "Sent" |
| For the owner, once | A free account at Cloudflare, without a payment card | A mail address that everyone can see |
| Upkeep | A small receiving program at Cloudflare; if it ever stops, the button only says "Try again later" | None |
| Rule 1 (network) | Extended to reports | Unchanged |

Not possible: public GitHub issues (everyone would see the receipts, and the user needs an account), and sending into a private GitHub repository (the key for it would be in the public app).

With Cloudflare nothing can cost money: at a limit the free plan refuses. The limits are 1 GB, about 400 reports at a time, and 1,000 stored entries a day. Because the address is in a public app, somebody could fill it with junk; then the button fails for a while, nothing else.

## Data safety

- **No receipt can change or get lost**: a report only reads. No database change, nothing written to the receipt's folder, nothing left in the app's storage; the pictures are made in memory. An export, import, save or delete never waits for a report, and a failed report changes nothing.
- **Never without a tap**: only Send starts it, for the one receipt on the screen; no retry in the background.
- **Never public**: a report never goes into a repository, an issue, a pull request, a test or a GitHub workflow (their results can be downloaded by anyone). It is worked on only in a session, whose copy is deleted there.
- **Nobody but the developer can read it**: sent encrypted; the receiving program can only store, never hand out; reading needs a key that is kept with the owner's Cloudflare account and the sessions, never in the repository or the app. Cloudflare stores the reports encrypted, but holds the keys itself.
- **Deleted after 90 days** by the storage itself, not by a task somebody could forget.
- **The app connects only to GitHub and this one address**, enforced by the network security configuration from the updates step.
- **Known limits**: a report has no name on it, so a single one cannot be found again for a user who wants it deleted earlier. Sending the same receipt twice is possible. A report above 25 MB (roughly ten pages) cannot be stored as one piece.

### Rules and docs that change after approval

- `docs/CONSTRAINTS.md`, rule 1: the network is used for updates, and for a report of one receipt, only after the user taps Send on a question that says what is sent.
- `README.md`: a section "Reporting a mistake" with the full list, who receives it, how long it is kept and how to reach the developer; the introduction. `docs/DECISIONS.md`; `docs/IDEAS.md`: this idea goes. `lab/README.md`: how reports are fetched, and the rule "never public".

## Facts checked

- **The rules work only on the stored text, its confidences and the day of the scan** (`ReceiptRules.read`), so a report shows a mistake of the rules exactly.
- **The text alone is not enough**: many of the 495 wrong totals in `lab/RESULTS.md` come from print that was misread or not read at all, which only the picture shows. Leaving out the picture would also hide little, because names and card digits are in the text too.
- **Pictures**: imported photos are stored with all their hidden data, which can include the place. A new copy at the size the app reads (12 megapixels) carries none; 13 receipt photos gave 0.7 to 2.9 MB each.
- **Whether a value was corrected** is already stored: found and typed values stand side by side (`ReceiptValues`). No new column is needed.
- **Cloudflare's documentation**: free plan 1 GB, 1,000 written entries a day, 25 MB per entry; above a limit "further operations of that type will fail with an error"; entries can carry an expiry and are then deleted; encrypted when stored; "no credit card required". Its larger storage (R2) needs a checkout and bills overuse, so it is not used.
- **What other apps do**: ACRA, a common open-source library for problem reports on Android, offers both ways, sending by itself and through the user's mail app. Google Play's rules ask for a clear notice in the app before such data is sent, and a tap that agrees to it; the question (4) is built that way, although the app is not in the Play Store.
- **EU law (GDPR, article 13)** asks to tell people who receives the data, how to reach them, what for and for how long; hence question 5. Not checked by a lawyer.
- **Not tried**: Cloudflare itself, since there is no account yet. An old report (about 2022) says its free addresses are blocked in mainland China; the button would then say that it couldn't send.

## Tests

- The button appears for a wrong, a missing and several corrected values, for a changed currency; not for a value saved unchanged, a changed note, in the trash, or without an image.
- The report holds exactly the table above: nothing of the note, the time, the receipt's id or other receipts; the pictures carry no hidden data, also from PNG, WebP and HEIC, turned photos and very long images.
- Nothing is sent before Send, after Cancel or by itself later; sent, no internet, refused, no answer, cancelled halfway, a double tap, the app closed meanwhile; against a stand-in for the receiving side in the tests.
- Database and `filesDir` are byte for byte the same after every outcome; sending while an export, an import or the text recognition runs.
- The receiving program: stores a proper report with its expiry; refuses anything else, too large, or with the store full; gives nothing out.
- Exactly the same permissions as after the updates step; only GitHub and the one address are trusted.
- Screenshots, light and dark, also at 200 % font size: the button in every state and the question, sending, failed and sent.

## Manual test on device

1. Install the linked build over "Echinos Debug" and open a receipt you don't mind sending. Change its total, tap Save, then "Report mistake" and "Send": "Report sent" appears. Say so in the conversation: the coordinator checks that the report arrived and is readable, and deletes it.
2. Turn on airplane mode and report it again: "Couldn't send the report". Turn it off and tap "Try again": it is sent.

## Questions for the owner

1. **How does the report reach you?** a) Straight from the app, through a free Cloudflare account that you create once, step by step with the coordinator. b) Through the user's mail app, to an address of yours that everyone can see. Recommended: a, because one tap is enough, the user stays unknown to you, and the reports delete themselves. It also means that you agree to the change of rule 1 above.
2. **Where is the button?** Design 1, 2 or 3. Recommended: 1.
3. **Is the picture always sent?** a) Always. b) The user can leave it out. Recommended: a, because without it most reading mistakes cannot be explained, and the text holds the names anyway.
4. **How long are reports kept?** a) Deleted by themselves after 90 days. b) Kept for good as private test receipts, which makes later checks better, but then strangers' receipts pile up and the question has to say so. Recommended: a.
5. **How can people reach you about their data?** a) A separate e-mail address, only for this app. b) Only the public GitHub issues page. Recommended: a, because a question about one's own receipt should not have to be public.
