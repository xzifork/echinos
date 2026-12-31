Draft — not approved

# Multi-select

Long-press receipts in the list and move them to the trash together. Two agents debated the design, together with the next step, [Folders](folders.md); on this step they agree. The drawings are in `docs/plans/multi-select/`, each `-light` and `-dark`.

## What changes for the owner

- **Selecting (`1-selecting`, `1-large-font`)**: a long press on a receipt selects it. From then on a tap selects or deselects, and no receipt opens. ✕, Back, or deselecting the last one ends it.
- **The look**: every thumbnail gets a circle, a ticked one on a tinted row when selected. "New" receipts keep only their "New" tag meanwhile, so the tint means one thing.
- **At the top** "3 selected" and "Select all" take the place of the search field and ⋮. At large font sizes only the number shows. "Select all" takes everything the list shows, or everything a search found.
- **At the bottom** "Move to trash" takes the place of Photos and Scan, and of the filters during a search. "Saving receipt…" still shows above it, and "Couldn't save the receipt." still appears.
- **The list holds still**: it stays exactly as it was when selecting began, the cards above it too. New receipts and what was read meanwhile appear when it ends. The list, or the search, is then where it was; a save that finished meanwhile neither scrolls it nor ends the search.
- **The question (`2-question`)**: "Move 3 receipts to trash?" with "4 pages. You can restore them for 30 days." For a single one it is the receipt screen's question, which names no pages.
- **Afterwards**: "3 receipts moved to trash". If it fails: "Couldn't move to trash. Try again."

### Open, for the owner

- **Selecting in the trash (`3-trash`, `3-large-font`)**: the same long press, with "Restore" as the only action. The rows keep their height, and the pressed one stays in view above the new bar. "2 receipts restored" follows, and all of them are marked "New" in the list. If it fails: "Couldn't restore the receipts. Try again." Recommended, because "Select all" can move hundreds of receipts by mistake, and today they come back one by one.
- **A circle on every heading**, such as "November 2026" or "Found in the text", that takes the receipts under it. Recommended: a month otherwise needs a search with a filter, and in a search "Select all" also takes receipts that only mention the word somewhere in their text.

## Data safety

- **No change to the database's structure or the backup.** Moving to the trash and restoring change only `deleted_at`, as today; no file is touched.
- **All or none**: today's statement for one receipt runs for each selected one, all in one transaction and with the same time. When it fails, nothing has changed and the selection stays. One statement for all would fail above a number of receipts that differs between Android versions.
- **What shows as selected is what moves**, and the question counts exactly that. This is why the list holds still: otherwise another receipt could slide under the finger. After Android stopped the app, a selection keeps only the receipts that still show.
- **A receipt that was deleted permanently meanwhile** is skipped when restoring.
- **Leaving the app does not stop a move that was confirmed**, as with one receipt. The selection is kept only in saved UI state.
- **During an export** moving goes on as today: the export has read the receipts before, and only permanent deletes wait.
- **Nothing can be deleted permanently from a selection.**

### Facts checked

- Code: `moveToTrash` moves one receipt, only if it is not in the trash yet, and takes no lock. The app bar leaves out a title that does not fit, so the count has to be shortened. A receipt whose date is read moves in the list today. At large font sizes "Restore" stands below each row of the trash.
- Usual practice: Android's guide for Compose starts a selection with a long press and shows the count in the top bar. Files by Google puts "Move x files to Trash" at the bottom and asks once more. Compose's long press vibrates by itself.

## Tests

- Moving several: only `deleted_at` changes, the same for all; pages and files stay; every other receipt is untouched. A failure in the middle moves none. 2,000 at once. During an export the file holds every receipt.
- Restoring several, if it is part of the step: the same, and one deleted meanwhile is skipped.
- The list holds still while a save finishes, a receipt is read and an update is found, and catches up afterwards.
- The selection after rotation and a killed process; from a search, which is the same afterwards. The number in the question is always the number that moves.
- "Select all" in the list and in a search.
- TalkBack can start a selection, hears what is selected and can move it.
- End-to-end, in the shrunk release app: select two receipts, move them to the trash, restore them.
- Screenshots of every new state, light and dark, also at 200 % font size.

## Manual test on device

In "Echinos Debug":

1. Scroll the list with quick flicks, then long-press a receipt. Scrolling never selects, and the long press answers with a vibration.
