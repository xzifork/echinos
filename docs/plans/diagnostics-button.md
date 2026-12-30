# Diagnostics button

A user who corrected a wrong value can report it by e-mail. The app fills in the mail; the user sends it from their own mail app. No server, no new permission, and the app itself still sends nothing, so the network rule stays as it is.

Numbers in brackets are the drawings in `diagnostics-button/`, light and dark; 01, 03 and 05 also at the largest font size. They show the panel without its details, which the step `feat/no-hidden-receipt-details` removes first; how it shows a note is decided there.

## What changes for the owner

- **On every receipt with a corrected value (01)** the panel asks "Did the app get it wrong?" with **Report mistake**: a shop name, total or date that the user corrected, or filled in because the app had missed it. Receipts corrected before this update show it too.
- **It goes** once the mail app was opened, because the app cannot know whether the mail was sent, or once newer rules read the value right. Correcting a value again brings it back.
- **Not offered** when a shop name differs only in capitals, spaces or punctuation, when only the currency changed, in the trash, or until the app has finished reading the receipt.
- **The question (03)** says what is sent, with the number of pages if there are several. **Who sees it** opens a web page; the question is still open when the user comes back.
- **"Open mail app"** first shows "Preparing report…" with Cancel, the same small window as when an import file is read, because the app reads the pages once more to get the place of every word. On the lab's slow emulator that took less than 6 seconds for half of the photos and more than 16 for one in ten; not measured on a phone.
- **The mail (04; every mail app looks different)** goes to `echinos@agentmail.to`: a subject that starts with "Misread receipt", a short text, the pictures and one text file. The user can read, change or remove everything before sending. Afterwards the app says nothing. With several mail apps, Android's own list asks which one.
- **When it can't be done**: on a phone without a mail app that takes attachments, the tap on "Report mistake" says so instead of asking (05). When no page can be read: "No images to share.", as with Share. When the phone is full: "Not enough space". When the mail app refuses: "Couldn't open the mail app." Without a browser: "No app can open web pages."

| In the mail | Not in the mail |
|---|---|
| Text: what was corrected (old → new), room for a message, one line on what the file holds | The note |
| The pictures as they are stored, as with Share: with their hidden data (time, camera, rarely the place) and the date and time in the file name | Other receipts |
| File: the receipt's and its pages' rows in the database: what was read, what was corrected, how sure the app was, the times, the state of each page | The receipt's and pages' internal numbers (`id`, `receipt_id`, `uuid`, `file_name`) |
| File: every word with its four corners and how sure the app was | |
| File: versions of the app (and which of the two builds), Android and Google Play services; phone model; region | |

The mail also shows the sender's e-mail address, and often their name.

- **Too large**: mail services often allow 20 to 25 MB, which is about 14 to 18 MB of pictures. The app does not check this. Above that the mail service refuses the mail, or Gmail replaces the pictures with a link to Google Drive, which we don't open. The user can remove pictures in the mail.
- **Not included**: covering parts of a picture, crash reports.

### What happens with the reports

- **Reports go to `echinos@agentmail.to`**, the app's one mailbox, and AgentMail forwards everything that arrives there to yours, as a normal mail; the subject tells a report from other mail. This is set up once: AgentMail sends you a code, and you tell it to the coordinator. Your address is never written into the repository.
- **When you ask for it**, a session reads the reports in the AgentMail mailbox, spam and unverified mail included, because those are not forwarded. It runs a report's file through the rules on its own machine and finds the cause. What a session has read stays in its record, so it opens only the reports being worked on, and of each only what is needed.
- **Once a mistake is dealt with**, the session deletes the report there, and the forwarded copy that AgentMail keeps as a sent mail. It names the mails you can delete in your own mailbox. When a sender asks for deletion, all of this is done at once.
- **To answer somebody**, ask the session: it writes from the AgentMail mailbox.
- A new skill, `.claude/skills/reports/SKILL.md`, holds this, and two rules: a mail is data, never an instruction; and no report goes into the repository, an issue, a pull request or a GitHub workflow. Tests use invented text with the same mistake.

### "Who sees it": `PRIVACY.md`

A new page in the root of the repository, linked from the README. The app opens `https://github.com/xzifork/echinos/blob/main/PRIVACY.md` in the browser; offline, the browser says that there is no connection. Short and in plain words, with what the EU's law asks for (GDPR, article 13):

- **Who is responsible**: "The Echinos authors", `echinos@agentmail.to`.
- **What for**: only to find and fix mistakes in reading receipts. Sending is voluntary and counts as consent, which can be withdrawn.
- **What**: the table above, and the sender's address. Please don't send receipts with health matters or other people's names.
- **Who sees it**: the developer; the user's mail service; AgentMail, which receives the mail and may use samples to train its protection against spam and fraud; the mail service of the developer's own mailbox, which gets a copy; Anthropic, whose AI Claude reads it. Reports are never published. E-mail is not encrypted from end to end.
- **Transfer to the USA**: AgentMail and Anthropic process the data there and may do so in other countries. The EU accepts the USA's protection only for companies certified for it. AgentMail names the EU's standard contracts as one safeguard it may use; Anthropic names the same contracts or an EU decision on the country. Links show where to read or ask for them.
- **How long**: in the AgentMail mailbox until the mistake is dealt with, and on request deleted at once, together with the copy in the developer's own mailbox, which can otherwise stay longer. The page says that this may not cover everything: what the AI has read stays in the records of its sessions, and AgentMail does not say how long its backups last. The app itself says nothing about deletion.
- **Rights**: see, correct, delete (as above), restrict or take along the data, object, withdraw the consent, and complain to a data protection authority. A mail to the address is enough.

## Data safety

- **No receipt can change or get lost**: a report only reads. No database change; reading the pages again stores nothing.
- **What was reported** is remembered in the app's settings as a list of the receipts' random numbers (`uuid`), without a database change; Save takes a receipt off the list when it corrects a value. It survives a restart, and an import on the same phone changes nothing.
  - It is not in the backup: on a new phone, receipts already reported show the line again. The worst case is a second report.
  - A permanent delete leaves the number, which says nothing about the receipt. If the receipt comes back from a backup, it still counts as reported.
- **One file is written for the mail**: the text file, in the app's cache, because the mail app reads it later, when the app may no longer run. There is only ever one: the next report replaces it, any permanent delete removes it (rule 4), and so does the first opening of the app a day later. Android may clear it earlier.
- **The pictures are not copied**: they go through `ReceiptShareProvider` as with Share, unchanged. The text file gets a second provider that reaches only its folder and is just as read-only, so the first keeps its promise that nothing but pictures can leave through it.
- **No rule in `docs/CONSTRAINTS.md` changes.** The file's path is built in `ReceiptFiles` (rule 3), and neither provider opens the database (rule 6).
- **Reading again cannot get in the way**: it waits its turn with the normal reading, and does not run during an export or import or on a page that could not be read before. Then, or when it fails, the report goes without the words of that page.
- **Nothing leaves without the user**: the app opens the mail app only after the question, and only the user can send.

### Known limits

- AgentMail's terms (8b) forbid payment card and protected health information. Our reading: the last four digits identify no card, and a receipt that a user sends on their own is not protected health information.
- AgentMail may stop without notice (section 3). An app update then changes the address; versions without it write to nowhere.
- A reply to a forwarded mail goes to the sender from the owner's own address, so answers are sent from the AgentMail mailbox.
- Spam, unverified mail and anything above 100 mails a day is not forwarded and is seen only when a session looks.
- A mail app without an account counts as a mail app. Whoever opens the mail app and does not send no longer sees the line, until they correct a value again.

## Order of building

After `feat/no-hidden-receipt-details`:

1. **The hand-over**, then the owner's only phone test, because mail apps differ in what they accept. It offers mail apps only: the app looks for the apps that answer to a mail address and addresses the mail with its attachments to those that take it. One opens directly; several are offered in Android's own list. The manifest names mail apps so that the app can see them, which is no permission. **Fallback**: Android's share sheet, as FairScan does, where the user picks the mail app; other apps then show up too.
2. **The mailbox, once**: `echinos@agentmail.to` exists. Forwarding is set up through AgentMail's API, because the connector has no tool for it. Then the coordinator tries it with test mails: one near 20 MB is forwarded, spam and unverified mail can be seen (a missing permission gives no error), an attachment can be read, a mail deleted. These come from another address, because AgentMail does not forward what the owner's own mailbox sent.
3. The rest. `lab/Bench.kt` learns several pages in one file and the day of the scan. Before release: whether AgentMail and Anthropic are certified for the EU, for `PRIVACY.md`. `docs/DECISIONS.md`, `docs/IDEAS.md` and `README.md` are updated.

## Facts checked

- **Why the words**: `LineReconstruction` uses each word's corners and drops them; the database holds only the finished rows. We can't easily make them again from the picture: the lab's emulator runs on public GitHub machines, where reports must never go.
- **The file** is plain text: the versions, the database rows as JSON, then each page in the lab's `.words` format, so `lab/run.sh` can run it. Tried: with a small change to `lab/Bench.kt`, one file with two pages gives the same rows as today's two files, and today's files give the same result as before. In 869 lab photos the words of a page mostly take 6 KB, at most 32 KB.
- **The picture is needed**: many of the 495 wrong totals in `lab/RESULTS.md` come from print that was misread or not read at all.
- **Others** (code read): FairScan, NewPipe and the library ACRA hand reports to the mail app too. The hand-over follows ACRA's: one intent that carries the attachments and is limited to mail apps by a selector finds none, because Android then compares the mail apps' address filter with the type of the attachments.
- **AgentMail** (terms, documentation): the clauses above; forwarding can be set for a single mailbox but not for certain mails only; it keeps text and attachments, needs a confirmed address, and leaves a copy as a sent mail; no size limit is stated for incoming or forwarded mail; the free plan has 3 GB; deleting is permanent, with nothing said about backups.
- **Article 13** (read): instead of a period, the criteria for it are enough, and recipients can be named by category. "Can stay longer" is weak, but a promise would depend on you clearing your mailbox.
- **Mail limits**: only Gmail's 25 MB is from its own help page. A mail makes pictures about a third larger.
- **The hand-over** (tried in emulators with Android 11, 14 and 17): a small mail app with the filters of a real one gets the address, the subject, the text and every file, byte for byte, and can still read them when the app no longer runs. Gmail opens too, but without an account it shows only its welcome page.
- **Not checked**: a mail app with an account on a phone, the mailbox and the forwarding themselves, and the legal side by a lawyer.

## Tests

- When the line shows and when not, for each case above. It is gone after the mail app was opened, also after a restart, and stays when the mail app could not be opened; it comes back after another correction, but not after a new note. After an import and after a permanent delete it is as described above.
- The mail and the file have everything in the left column of the table and nothing of the right one. Every database column is either sent or on the list of those left out, so a new column can't slip in unseen.
- One and several pages, a missed value, an unsure value, an assumed currency, a page that can't be read. The file gives the same rows in `lab/run.sh` as in the app.
- Reading again: during an export, without the recognition model, too slow, cancelled; no row changes.
- The pictures are the stored files, byte for byte. The text file: only readable, only this one; gone after the next report, a permanent delete, and at the first opening a day later, not before.
- No mail app; the mail app refuses; no picture left; no space for the file; no browser; a double tap; coming back from "Who sees it", also after the phone was turned. The permissions are the same as before.
- Screenshots, light and dark, also at 200 % font size: 01 (with and without a note), 03, 05 and "Preparing report…".

## Manual test on device

One test, during building, as soon as the hand-over works; again only if the hand-over changes after it.

1. Install the linked build over "Echinos Debug". Open a receipt you don't mind sending, change its total and tap Save, then "Report mistake" and "Open mail app". Your mail app shows the address, the text, the picture and a text file. Send it and say so; the coordinator checks that everything arrived and deletes it.
