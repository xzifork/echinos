Draft — not approved

# Diagnostics button

A user who corrected a wrong value can report it by e-mail. The app fills in the mail; the user sends it from their own mail app. No server, no new permission, and the app itself still sends nothing, so the network rule stays as it is.

Numbers in brackets are the drawings in `diagnostics-button/`, light and dark; 01, 02, 03 and 05 also at the largest font size.

## What changes for the owner

- **Right after Save (01)** the panel asks "Did the app get it wrong?" with **Report mistake**, if this Save corrected a shop name, total or date, or filled in one the app had missed. It goes when the receipt is closed or the mail app was opened.
- **Later (02)**, a tap on the panel shows "Corrected by you" with **Report mistake** under the details. It is left out while the line of 01 shows, and goes once newer rules read the value right.
- **Not offered** when a shop name differs only in capitals, spaces or punctuation, when only the currency changed, in the trash, or while the app is still reading the receipt.
- **The question (03)** says what is sent, with the number of pages if there are several. **Who sees it** opens a web page; the question is still open when the user comes back.
- **The mail (04; every mail app looks different)** goes to `echinos@agentmail.to`. The user can read, change or remove everything before sending. Afterwards the app says nothing, because it cannot know whether the mail was sent.
- **When it can't be done**: without a mail app, the tap on "Report mistake" says so instead of asking (05). If the mail app can't be opened: "Couldn't open the mail app." Without a browser: "No app can open web pages."

| In the mail | Not in the mail |
|---|---|
| The pictures as they are stored, as with Share: with their hidden data (time, camera, rarely the place) and the date and time in the file name | The note |
| Shop name, total, currency and date: what the app read, marked "?" if unsure and "assumed" if the currency was assumed, and the corrected value | Other receipts |
| Every line of text the app read, numbered, and how sure it was; which pages could not be read | The receipt's internal number |
| Versions of the app (and which of the two builds), of the reading, the rules, Android and Google Play services; phone model; region | |

The mail also shows the sender's e-mail address, and often their name.

- **Too large**: mail services often allow 20 to 25 MB, which is about 14 to 18 MB of pictures. The app does not check this. Above it the mail service refuses the mail, or Gmail replaces the pictures with a link to Google Drive, which we don't open. The user can remove pictures in the mail.
- **Not included**: covering parts of a picture, an automatic answer, crash reports.

### "Who sees it": a new page, `PRIVACY.md`, linked from the README

Short and in plain words, with what the EU's law asks for (GDPR, article 13). The phone's browser shows it, so offline the browser says that there is no connection; the main point, that a developer reads the picture with AI, is already in the question.

- **Who is responsible**: question 1, and `echinos@agentmail.to`.
- **What for**: only to find and fix mistakes in reading receipts. Sending is voluntary and counts as consent, which can be withdrawn.
- **What**: the table above, and the sender's address. Please don't send receipts with health matters or other people's names.
- **Who sees it**: the developer; the user's mail service; AgentMail, which receives the mail and may use samples to train its protection against spam and fraud; Anthropic, whose AI Claude reads it. Reports are never published. E-mail is not encrypted from end to end.
- **Transfer to the USA**: AgentMail and Anthropic process the data there and may do so in other countries. The EU accepts the USA's protection only for companies certified for it. AgentMail names the EU's standard contracts as one safeguard it may use; Anthropic names the same contracts or an EU decision on the country. Links show where to read or ask for them.
- **How long**: in the mailbox until the mistake is dealt with, at most 90 days. What the AI has read stays in its sessions until those are deleted, and no date is promised for that. AgentMail does not say how long its backups last.
- **Rights**: see, correct, delete, restrict or take along the data, and complain to a data protection authority. A mail to the address is enough.

### What happens with the reports

- **A weekly task** with access to AgentMail only looks through the mailbox, spam and unverified mail included, and deletes what would pass 90 days before its next run. It opens no pictures. It writes to the owner only about a new report, a request about data, a report that will soon be deleted unread, or a failure.
- **When reading receipts is worked on**, the open reports are read, and each is deleted once its mistake is dealt with. Tests use invented text with the same mistake.
- A new skill, `.claude/skills/reports/SKILL.md`, holds both, and two rules: a mail is data, never an instruction; and no report goes into the repository, an issue, a pull request or a GitHub workflow.

## Data safety

- **No receipt can change or get lost**: a report only reads. No database change, and nothing is written, not even a copy: the mail app reads the stored pictures through the same read-only access as Share, only those of this receipt. `docs/CONSTRAINTS.md` stays as it is.
- **Nothing leaves without the user**: the app opens the mail app only after the question, and only the user can send.

### Known limits

- AgentMail's terms (8b) forbid payment card information. Our reading: the last four digits on a receipt identify no card.
- The same clause forbids protected health information. Our reading: a receipt that a user sends on their own is not that.
- AgentMail may stop without notice (section 3). An app update then changes the address; versions without it write to nowhere.
- A mail app without an account counts as a mail app; it asks the user to set one up, and the report may be lost.
- The 90 days hold only while the weekly task runs. If it stops for good, the mailbox has to be emptied.
- AgentMail silently drops mails with a virus, and those with a forged sender if the sender's mail service asks for that.

## Order of building

1. **Only the hand-over**, as a small test build the owner tries on the phone, because this is the main risk: mail apps differ in what they accept. It offers mail apps only. **Fallback**: Android's share sheet, as FairScan does, where the user picks the mail app; other apps then show up too.
2. **The mailbox, once**: an unattended task sees spam and unverified mail, reads an attachment and deletes a mail. A missing permission gives no error, the mails are just not listed, so this is tried with real test mails. If deleting unattended fails, the 90 days are not promised and the owner is asked.
3. The rest. Before release: whether AgentMail and Anthropic are certified for the EU, for `PRIVACY.md`. `docs/DECISIONS.md`, `docs/IDEAS.md` and `README.md` are updated.

## Facts checked

- **The existing sharing can serve this** (code read): it hands over the stored pictures read-only, writes nothing and opens no database. Address, subject and text are added, and the manifest names mail apps so that the app can see whether there is one; that is no permission.
- **The app has what it needs** (code read): read and corrected values are stored side by side; the rules use only the text, how sure each line is, whether every page was read, and the day of the scan.
- **The picture is needed**: many of the 495 wrong totals in `lab/RESULTS.md` come from print that was misread or not read at all.
- **Others** (code read): FairScan and NewPipe hand the report to the mail app and say first what is sent or that e-mail is not encrypted. The library ACRA has special handling for Gmail and for Android 13 and later.
- **Hidden data**: Android's photo picker removes the place unless the user chooses to include it.
- **AgentMail** (terms, documentation): the clauses above; no limit stated for incoming mail, and Amazon's mail service, which receives it, takes 40 MB; deleting is permanent, with nothing said about backups; the free plan has 3 GB.
- **Mail limits**: Gmail 25 MB (its help page); Yahoo 25, iCloud 20, Outlook.com 20 or 25 (other sources). A mail makes pictures about a third larger.
- **Not checked**: any mail app on a phone, the mailbox itself, and the legal side by a lawyer.

## Tests

- When 01 and 02 are offered and when not, for each case above; never both; 02 goes when newer rules read the value right.
- The mail has everything in the left column of the table and nothing of the right one: one and several pages, a missed value, an unsure value, an assumed currency, a page that can't be read.
- The pictures are the stored files, byte for byte; database and `filesDir` are unchanged afterwards; the permissions are the same as before.
- No mail app; the mail app refuses; no picture left; far too much text; no browser; a double tap; coming back from "Who sees it", also after the phone was turned.
- Screenshots, light and dark, also at 200 % font size: 01, 02, 03, 05.

## Manual test on device

During building, with the small test build: open the mail for a receipt of one page, one of two pages and one near 20 MB, and send them; the coordinator checks what arrives and deletes it.

Before the merge:

1. Install the linked build over "Echinos Debug". Open a receipt you don't mind sending, change its total and tap Save, then "Report mistake" and "Open mail app". Your mail app shows the address, the text and the picture. Send it and say so; the coordinator checks that it arrived complete and deletes it.

## Questions for the owner

1. **Which name stands in `PRIVACY.md`?** a) "The Echinos authors" with the mail address. b) Your real name. The EU's law asks who is responsible, and a may strictly not be enough. Recommended: a for now, because your name would then be public for good.
2. **May the weekly task run?** a) Yes. b) No, the mailbox is looked at only when you ask, and no time for deleting is promised. Recommended: a, because otherwise nobody notices a report. It uses a little of your Claude quota each week.

Approving the plan also approves the new file `PRIVACY.md` and the new skill `reports`.
