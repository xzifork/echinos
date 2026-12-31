Draft — not approved

# Multi-select

Long-press receipts in the list and move them to the trash together. How it looks and works is still open: two agents debate it first, together with [Folders](folders.md), the step after this one.

## What changes for the owner

Set so far (`docs/ROADMAP.md`):

- A long press on a receipt in the list starts selecting. The selected receipts move to the trash together, after a question that names how many receipts and pages they are.
- As from the receipt screen, they stay in the trash for 30 days and can be restored there.

To come from the debate: how selected receipts look, where the action stands, what taps and Back do meanwhile, selecting during a search, and the words of the question.

### What the design has to fit

- **The question for one receipt names no pages today**: it shows the thumbnail, "Move to trash?" and "You can restore it for 30 days." Only "Delete permanently?" names them.
- **"New" receipts** already have a tinted background and a bar at the left edge, so a selected one must look different.
- **At the bottom** stand Photos and Scan, during a search with the two filters above them; at the top the search field and ⋮. In the app bar a title that does not fit beside its buttons is left out, which would drop a count at large font sizes.
- **A finished save** scrolls the list to the new receipt, and ends a search that was open when it started.
- **"Moved to trash" has no Undo** (owner decision). The trash restores one receipt at a time.

## Data safety

- **No change to the database's structure or the backup.** Moving to the trash sets only `deleted_at`, as today; no file is touched.
- **All or none**: the selected receipts move in one transaction, with the same time. When it fails, none has moved, the app says so and the selection stays.
- **What is asked is what moves**: exactly the receipts that show as selected and that the question counts. A receipt that arrives meanwhile is never added to the selection, and one that no longer shows in the list, or in what a search found, no longer counts.
- **Selected by the receipt, not by its place**: the list moves when a receipt is saved or read. The local number (`id`) is never used again for another receipt.
- **Leaving the app does not stop a move that was confirmed**, as with one receipt. A selection alone changes nothing, and is kept only in saved UI state.
- **During an export** moving goes on as today: the export has read the receipts before, and only permanent deletes wait.

### Facts checked

- Code: `moveToTrash` in `ReceiptDao` and `ReceiptRepository` moves one receipt, only if it is not in the trash yet, and takes no lock. The list has no long press today.
- Usual practice: Android's guide for Compose starts a selection with a long press and shows the count in the top bar. Files by Google puts "Move x files to Trash" at the bottom and asks once more. Compose's long press vibrates by itself.

## Tests

- Moving several: only `deleted_at` changes, the same for all; pages and files stay; every other receipt is untouched. One that is already in the trash or gone is skipped. A failure in the middle moves none.
- Many at once: 2,000 receipts.
- The selection: after a save, after a receipt was read and moved in the list, after a search changed, after rotation and a killed process. The number in the question is always the number that moves.
- During an export: the file holds every receipt.
- Restoring each of them from the trash brings back the same receipt.
- TalkBack can start a selection, hears what is selected and can move it.
- End-to-end, in the shrunk release app: select two receipts, move them to the trash, restore one.
- Screenshots of every new state, light and dark, also at 200 % font size.

## Manual test on device

Written once the design is chosen: only what a real phone shows, such as whether the long press feels right while scrolling. Stored data keeps its form, so there is no install-over step.
