Draft — not approved

# Multi-select

Long-press receipts in the list and move them to the trash together. Two agents debated the design, together with the next step, [Folders](folders.md); on this step they agree. The drawings are in `docs/plans/multi-select/`, each `-light` and `-dark`.

## What changes for the owner

- **Selecting (`1-selecting`, `3-large-font`)**: a long press on a receipt selects it. From then on a tap selects or deselects, and no receipt opens. ✕, Back, or deselecting the last one ends it.
- **The look**: every thumbnail gets a circle, a ticked one on a tinted row when selected. "New" receipts keep only their "New" tag meanwhile, so the tint means one thing.
- **At the top** "3 selected" and "Select all" take the place of the search field and ⋮. At large font sizes only the number shows. "Select all" takes everything the list shows; during a search, everything it found, which is how to take a whole month or shop.
- **At the bottom** "Move to trash" takes the place of Photos and Scan, and of the filters during a search.
- **The list holds still**: no receipt changes its place while selecting. New receipts, and places that change because a receipt was read, wait until it ends. The list, or the search, is then where it was; a save that finished meanwhile neither scrolls it nor ends the search.
- **The question (`2-question`)**: "Move 3 receipts to trash?" with "5 pages. You can restore them for 30 days." For a single one it is the receipt screen's question, which names no pages.
- **Afterwards**: "3 receipts moved to trash".
- **In the trash (`4-trash`; the owner decides)**: the same long press, with "Restore" as the only action. Today every receipt is restored one by one, and moving to the trash has no Undo.

## Data safety

- **No change to the database's structure or the backup.** Moving to the trash and restoring change only `deleted_at`, as today; no file is touched.
- **All or none**: the selected receipts move, or come back, in one transaction. When it fails, nothing has changed, the app says so and the selection stays.
- **What shows as selected is what moves**, and the question counts exactly that. This is why the list holds still: otherwise another receipt could slide under the finger.
- **A receipt that was deleted permanently meanwhile** is skipped when restoring.
- **Leaving the app does not stop a move that was confirmed**, as with one receipt. The selection is kept only in saved UI state.
- **During an export** moving goes on as today: the export has read the receipts before, and only permanent deletes wait.
- **Nothing can be deleted permanently from a selection.**

### Facts checked

- Code: `moveToTrash` moves one receipt, only if it is not in the trash yet, and takes no lock. The app bar leaves out a title that does not fit, so the count has to be shortened. A receipt whose date is read moves in the list today.
- Usual practice: Android's guide for Compose starts a selection with a long press and shows the count in the top bar. Files by Google puts "Move x files to Trash" at the bottom and asks once more. Compose's long press vibrates by itself.

## Tests

- Moving several: only `deleted_at` changes, the same for all; pages and files stay; every other receipt is untouched. A failure in the middle moves none. 2,000 at once. During an export the file holds every receipt.
- Restoring several, if it is part of the step: the same, and one deleted meanwhile is skipped.
- The list holds still while a save finishes and while a receipt is read, and catches up afterwards.
- The selection after rotation and a killed process; from a search, which is the same afterwards. The number in the question is always the number that moves.
- "Select all" in the list and in a search.
- TalkBack can start a selection, hears what is selected and can move it.
- End-to-end, in the shrunk release app: select two receipts, move them to the trash, restore them.
- Screenshots of every new state, light and dark, also at 200 % font size.

## Manual test on device

In "Echinos Debug":

1. Scroll the list with quick flicks, then long-press a receipt. Scrolling never selects, and the long press answers with a vibration.
