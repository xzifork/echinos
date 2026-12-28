Draft — not approved

# Recognition — Reading a page a second time

One part of the recognition work for 0.3.0. The rules in `extraction/` are reworked separately and are only called here, through `ReceiptRules.rows` and `ReceiptRules.read`.

## What changes for the owner

- Some receipts that had no date or no total now have one, and some totals lose their "?" or are corrected. Names, sure values and everything typed stay as they are. No screen changes.
- First values appear as early as today: every new page is read once before any page is read twice. A missing date, or a better total, can follow a little later, and the receipt then moves to its date in the list.
- Receipts already on the phone get this by themselves after the update. 0.3.0 reads every page again anyway (tall print); about four to five in ten receipts then take a second reading.
- Tapping such a value shows the receipt where the value stands, as for any other value.

### The rule (proposal, for the owner to approve)

A page is read a second time when the receipt has no date, or no total or one with "?".

| | Taken from the second reading | "?" |
|---|---|---|
| Date | only when the first reading has none | always |
| Total | when the first reading has none | only if the second reading is unsure too |
| Total | when the first has "?" and the second is sure | gone if both show the same amount, otherwise it stays |

In every other case the first reading stands. A total with "?" in both readings keeps it even when the amounts are equal: over the four photo sets such totals were wrong in about 215 of 975. When the second was sure, the same amount was right in 80 of 82, a different one in 30 of 35.

### Measured

- With this rule on the 669 photos: 9 to 12 totals and 17 or 18 dates better, none worse. 2 totals and 5 dates were filled in wrongly, all with "?". 15 to 18 right totals lost their "?", and 1 wrong one. The ranges are three states of the rules, which are still being worked on.
- On the oldest 2,877 photos, where this way was found: totals 34 better, 2 worse; dates 54 better, 1 worse. The two totals had a "?" before and keep it.
- **75 % means the height only.** In all measurements the page was enlarged as today and then squeezed to 75 % of its height, its width unchanged, without the extra look at tall print.
- **Cost**: 277 to 298 of the 669 photos (41 to 45 %) are read twice, 48 % in the other sets. On the development machine the second reading takes as long as the first; a phone was not measured. About 175 of them are read twice only because the total has a "?"; they give 5 to 7 of the better totals.
- Every photo was a receipt of one page. Nothing is measured for several pages.

## Data safety

### How it fits in

- **Store the second text, not its values.** A new column, `receipt_pages.ocr_second_text`: NULL = not read twice, empty = tried and nothing usable. Its confidences are left out on purpose: only the rule for the name uses them, and the name never comes from the second text. The values are always made from both texts, so new rules need no photo again, and nothing else has to be remembered: which pages are due follows from what is stored.
- **Which pages are due** is one more case in the query that picks the next page (`nextPageToRead`): the page is read, its second text is NULL, the present rules have run on its receipt, and the receipt has no date, or no total or one with "?". A value the user typed, checked or emptied counts as decided and is never a reason. When a page of the receipt could not be read, which always puts a "?" on the total, only a missing value is a reason. Order: never-read pages, then receipt by receipt, the newest first, and within one its first readings before its second ones.
- **Reading** uses today's run, lock, timeouts and memory fallback. `readWords` gets the height to squeeze to; pieces of long pages are squeezed one by one. Where the reading falls back to the image that is not enlarged (too little memory, a recognizer error, the last attempt), that image is squeezed to 75 % of its height all the same; this was not measured. The enlarged image is freed before the recognizer starts, so memory stays about as today.
- **Values** (`ReceiptExtraction`, outside `extraction/`): the rules run on the first texts as today, then once more with each page's second text in place of its first, and the rule above is applied. A page whose second text is empty takes part with its first; if all are empty there is no second run. If the rules throw on the second run, the result of the first is stored. A total is taken with its own currency sign, or else the one already found.
- **Several pages**: second texts count only once every read page of the receipt has one, so the values change once, not page by page.
- **When the rules change**, they run on both texts at the start of a run, before a page is picked. A receipt that then lacks a value gets its second reading by itself.
- **When the first reading is redone** by a later version, a new first text clears the second one, which is read again directly after if it is still needed; a value that came from it is missing until then. A failed redo keeps both.
- **Search** uses the first text only, so nothing is found twice. **The editor** offers the same buttons as today and also looks in the second text for the place of the value it shows.
- `READING_VERSION` and `ReceiptRules.VERSION` do not rise for this: the first text and the rules are the same.

Simpler ways that were compared:

| Way | Why not |
|---|---|
| Decide while the page is open, page by page | No new query, but most pages of a long receipt have no date or total of their own and would all be read twice; new rules could not ask for a second reading |
| Read every page twice | Simplest, but doubles the reading of all pages for the same gain |
| Store only the values found | Every change of the rules would need the photos again |
| Put both texts in the present column | No migration, but search, the editor and the rules would each have to take them apart |

### What could lose data

- **Schema 6, migration 5 → 6**: two `ADD COLUMN`s, `ocr_second_text TEXT` and `ocr_second_attempts INTEGER NOT NULL DEFAULT 0`, and no other change. Schema 5 is on phones with 0.2.0 and stays frozen. The safety copy before the upgrade works as before (rule 9), and no automatic delete runs in that start (rule 6).
- **A second reading writes only** the two new columns and, so that the rules run again, the receipt's `extraction_version`. It never changes the page's status, first text or first attempts, so a failure cannot turn a read page into a failed one or lose its text. Typed values, `updated_at`, `deleted_at` and image files are never touched.
- **It always ends**: interrupted, the page is still due and the next run goes on. Its own attempts are counted in `ocr_second_attempts` before the image is opened; after the third, or with a missing image, the empty text is stored and the page is not due again.
- **Export and import**: a second reading waits for them like any other. The new columns are not exported and start as NULL and 0 on import, so `format_version` stays 2 and backups of every version import as before; imported pages are read from their images.

Docs changed with it: `docs/DECISIONS.md` (the second reading, schema 6), `lab/RESULTS.md`.

## Tests

- Migration 5 → 6 and from every older version: every row and value kept, `deleted_at` included, NULL too; `SchemaIdentityHashTest` (6); `ArchiveColumnCoverageTest`; the committed backups of both versions still import; a backup made after a second reading holds nothing of it.
- When a page is read twice: each reason alone; not for sure values, nor for values typed, checked or emptied; with a failed page only for a missing value; once only, also when it found nothing.
- What is taken: every row of the table above, and both readings with "?" (same and different amount); the name, a sure total, a found date and typed values never change; the sign that goes with the total.
- A second reading that found nothing on one page (its first text takes part) and on all (no second run); rules that throw on the second run (the first result is stored).
- Several pages: a missing value on any page; the values change only when the last page was read twice, also when a page needs several attempts.
- Order: new pages first; after an update a receipt's second reading directly follows its first.
- Interrupted: stopped or killed during a second reading, three crashes, timeout, missing image, too little memory, recognizer failing on every page, export or import starting meanwhile, receipt deleted or value typed meanwhile. Each time the first text, the status, the first attempts and the values found before are still there and the run ends.
- Versions: receipts read by 0.2.x; new rules use both texts without a photo; new rules that lose a value ask for a second reading; a new first reading clears the second text, a failed one keeps both.
- The image given to the recognizer: 75 % of the enlarged height as the page stands upright, for turned, mirrored and long pages, and 75 % of the plain height where it is not enlarged; words are placed as in the first reading.
- Search finds only the first text; the editor opens at the place of a value from the second one, also on a later page.
- Before delivery the finished code reads the 669 photos: the gains and losses are about those above.

## Manual test on device

1. Before installing, note one or two receipts without a date. Install over the previous build of "Receipt Vault Debug" and open it. The list and the trash still hold the receipts, and an image opens.
2. Leave it open until all receipts are read again. The app stays usable and does not close by itself.
3. Open the receipts you noted. If one now has a date with "?", tap it: the receipt is shown where the date stands. If none has, tell me; that is not an error by itself.
