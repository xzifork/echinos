Draft — not approved

# Recognition — Reading a page a second time

One part of the recognition work for 0.3.0. The rules in `extraction/` are reworked separately and are only called here, through `ReceiptRules.rows` and `ReceiptRules.read`.

## What changes for the owner

- Some receipts that had no date or no total now have one, and some totals lose their "?" or are corrected. A date found this way always has a "?". Names, sure values and everything typed stay as they are. No screen changes.
- First values appear as early as today: every new page is read once before any page is read twice. A missing date, or a better total, can follow a little later, and the receipt then moves to its date in the list.
- Receipts already on the phone get this by themselves after the update. 0.3.0 reads every page again anyway (tall print); about four to five in ten receipts then take a second reading.
- Tapping such a value shows the receipt where the value stands, as for any other value.

**Open question: the "?" when the two readings show different totals.** The first is marked "?", the second is sure and shows another amount. The second is taken either way.

- A (as measured): shown without "?".
- B (recommended): it keeps its "?". The "?" goes only when both readings show the same amount, or when the first had none and the second is sure.

On the four photo sets together, the same amount twice was right in 83 of 85, a different one in 33 of 38. B costs a "?" on right totals but never hides one of those errors, which is what the "?" is for.

### Measured

- Counted again on the 669 photos with the rules being worked on: totals 15 better, 0 worse; dates 17 better, 0 worse; 5 dates and 2 totals filled in wrongly, all with "?". The figures shift a little with every change of the rules.
- **75 % means the height only.** In all measurements the page was enlarged as today and then squeezed to 75 % of its height, its width unchanged, without the extra look at tall print.
- **"Has cents" means a stored amount with decimals** ("42.85", not "4285"). The last measurement counted whole numbers as having cents; done as decided, 15 instead of 12 totals get better on the 669 photos, and on the oldest 2,877 photos 34 get better and 2 worse instead of 41 and 6.
- **Cost**: 286 of the 669 photos (43 %) are read twice, 48 % in the other sets. On the development machine the second reading takes as long as the first; a phone was not measured. 182 of the 286 are read twice only because the total has a "?"; they give 10 of the 15 totals and none of the dates.
- Every photo was a receipt of one page. Nothing is measured for several pages.

## Data safety

### How it fits in

- **Store the second text, not its values.** One new column, `receipt_pages.ocr_second_text`: NULL = not read twice, empty = tried and nothing usable. The values are always made from both texts, so new rules need no photo again, and nothing else has to be remembered: which pages are due follows from what is stored.
- **Which pages are due** is one more case in the query that picks the next page (`nextPageToRead`): the page is read, its second text is NULL, the present rules have run on its receipt, and the receipt has no date, or no total or one with "?", neither found nor typed. If the user typed or checked both values, nothing is read. Order: never-read pages, then receipt by receipt, the newest first, and within one its first readings before its second ones.
- **Reading** uses today's run, lock, attempts, timeouts and memory fallback. `readWords` gets the height to squeeze to; pieces of long pages are squeezed one by one. The enlarged image is freed before the recognizer starts, so memory stays about as today.
- **Values** (`ReceiptExtraction`, outside `extraction/`): the rules run on the first texts as today. If a page has a second text, they run once more on the receipt with that text in place of the first, and the decided rule fills the gaps. A total is taken with its own currency sign, or else the one already found. The rules run after every page, so a receipt with several pages stops as soon as nothing is missing.
- **When the rules change**, they run on both texts at the start of a run, before a page is picked. A receipt that then lacks a value gets its second reading by itself.
- **When the first reading is redone** by a later version, a new first text clears the second one, and it is read again directly after. A failed redo keeps both.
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

- **Schema 6, migration 5 → 6**: one `ADD COLUMN ocr_second_text TEXT`, no default and no other change. Schema 5 is on phones with 0.2.0 and stays frozen. The safety copy before the upgrade works as before (rule 9), and no automatic delete runs in that start (rule 6).
- **A second reading writes only** the new column, the page's attempts and the receipt's `extraction_version`. It never changes the page's status or first text, so a failure cannot turn a read page into a failed one or lose its text. Typed values, `updated_at`, `deleted_at` and image files are never touched.
- **It always ends**: interrupted, the page is still due and the next run goes on. The attempt is counted before the image is opened, as today; after the third, or with a missing image, the empty text is stored and the page is not due again.
- **Export and import**: a second reading waits for them like any other. The new column is not exported and is NULL on import, so `format_version` stays 2 and backups of every version import as before; imported pages are read from their images.

Docs changed with it: `docs/DECISIONS.md` (the second reading, schema 6), `lab/RESULTS.md`.

## Tests

- Migration 5 → 6 and from every older version: every row and value kept, `deleted_at` included, NULL too; `SchemaIdentityHashTest` (6); `ArchiveColumnCoverageTest`; the committed backups of both versions still import; a backup made after a second reading holds nothing of it.
- When a page is read twice: each reason alone; not for sure values, not when both were typed or checked; once only, also when it found nothing.
- What is taken: every case of the decided rule and of the "?" above; a date always with "?"; the name, a sure total, a found date and typed values never change; the sign that goes with the total.
- Several pages: a missing value on any page; the second reading stops when nothing is missing; a page that could not be read.
- Order: new pages first; after an update a receipt's second reading directly follows its first.
- Interrupted: stopped or killed during a second reading, three crashes, timeout, missing image, too little memory, recognizer failing on every page, export or import starting meanwhile, receipt deleted or value typed meanwhile. Each time the first text, the status and the values found before are still there and the run ends.
- Versions: receipts read by 0.2.x; new rules use both texts without a photo; new rules that lose a value ask for a second reading; a new first reading clears the second text, a failed one keeps both.
- The image given to the recognizer: 75 % of the enlarged height as the page stands upright, for turned, mirrored and long pages; words are placed as in the first reading.
- Search finds only the first text; the editor opens at the place of a value from the second one, also on a later page.
- Before delivery the finished code reads the 669 photos: no right value becomes wrong, and the gains are about those above.

## Manual test on device

1. Install over the previous build of "Receipt Vault Debug" and open it. The list and the trash still hold the receipts, and an image opens.
2. Leave it open until all receipts are read again. The app stays usable and does not close by itself.
3. Open a receipt that had no date before and now has one with "?", and tap the date. The receipt is shown where the date stands. If no receipt got a date, tell me; there is nothing to check here.
