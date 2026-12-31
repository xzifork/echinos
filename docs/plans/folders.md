Draft — not approved

# Folders

The user sorts receipts into folders for whatever they like; the app only offers them. Built after [Multi-select](multi-select.md) and designed together with it, in the same debate. The drawings are in `docs/plans/folders/`, each `-light` and `-dark`; `a` and `b` are the one point on which the two designs still differ, and the others are drawn as b.

## What changes for the owner

- **A receipt is in one folder or in none.** No folders in folders. An empty folder stays, because one like "To reimburse" is empty again and again.
- **The main list still shows every receipt**, with its folder as a small grey line (`1b-list`). Without folders nothing looks different, apart from "New folder" in ⋮ and "Move to folder" while selecting.
- **The row of folders** stands above Photos and Scan, in alphabetical order, with "No folder" last, which shows what is not sorted yet. A very long name is cut with "…".
- **An open folder is a place of its own**: "← To reimburse", a search icon, and ⋮ with "Rename folder" and "Delete folder" ("No folder" has no ⋮). Its name is shortened at large font sizes, never left out. Update cards show here too. Back leads to the main list.
- **Scan and Photos in an open folder** put the receipt into it. The open folder stays when Android stops the app behind the scanner, and closes when the app is removed from Recents.
- **An empty folder (`6-empty`)** says how to fill it, which also teaches the long press. An empty "No folder" says "Every receipt is in a folder".
- **A new folder (`10-new-folder`)**: from ⋮ it opens at once, ready to scan into. From "Move to folder" the receipts go into it in one go, and Cancel leads back to the selection. A name that is taken: "You already have a folder with this name."
- **Moving (`3-selecting`, `4-sheet`)**: "Move to folder" beside "Move to trash" opens the list of folders, with "New folder" first. The folder that all selected receipts share is ticked. One tap moves, without a question.
- **Afterwards (`5-undo`)** the message has "Undo" for 10 seconds, because a folder, unlike the trash, is no way back to where the receipts were. It counts only receipts that changed their folder.
- **On the receipt screen (`7-receipt`)** a line in the panel shows the folder and changes it: "Add to folder" when it has none, no line while there are no folders. In the trash it is only text.
- **Searching (`8-search`, `9-filter`)**: the folder is one more filter, "Folder", once there are folders. A search opened in a folder starts with it, and the empty field then says "Search in To reimburse".
- **Deleting a folder (`11-delete-folder`)**: "Its 3 receipts stay, without a folder." counts those the folder shows. For an empty one the question is the title alone.

| Message | One receipt | Several |
|---|---|---|
| Moved | Moved to "Personal" | 3 receipts moved to "Personal" |
| Moved to "No folder" | Taken out of its folder | 3 receipts taken out of their folders |
| Failed | Couldn't move to the folder. Try again. | the same |

### Open, for the owner

**The row inside an open folder**

| | a (`1a-list`, `2a-folder`) | b (`1b-list`, `2b-folder`) |
|---|---|---|
| The row | stays, with "All" first everywhere and the open folder tinted | only on the main list, without "All" |
| For it | another folder is one tap away | more room for the list, most of all at 200 % font size (`2a-large-font`, `2b-large-font`), and one way back instead of two |
| Removing the folder's filter in a search | also leaves the folder | only widens the search; ending it leads back to the folder |

Recommended: b.

**The rest**

- **Where a scan from a search goes.** `8-search` looks the same whether the folder was open or only chosen as a filter. Recommended: into the folder the screen names when Scan or Photos is tapped, and into none when it names none.
- **Empty folders in a backup.** (1) A backup lists every folder, so the empty ones come back too, also those deleted since. (2) It holds only the folder's name on each receipt, so an empty folder is made again by hand. Recommended: 2, because it is simpler and an empty folder holds nothing but its name.
- **Undo after deleting a folder**, too, because the sorting is lost with it. Recommended. The button is then dark; without Undo it is red, as drawn, like everything that cannot be undone.
- **"Saved to the Echinos folder."**, the message after saving to the gallery, will sound like one of these folders. Recommended: "Saved to your gallery, in the Echinos folder."
- **Finding a folder's name with the search**, which shows on every row but is not searched.

## Data safety

### On the phone

- **Schema version 6**: a new table `folders` (`id`, `name`) and a new column `folder_id` on the receipts, empty for every existing receipt. The receipts table is only extended. Nothing that is stored today changes, and the database files are copied before the upgrade as always.
- **Rule 8 in `docs/CONSTRAINTS.md` needs the owner**: "Migrations use only `ADD COLUMN`, a new table with its indices, or a table rebuild." Today it allows no new table and no index. Adding them touches no receipt.
- **A folder never gets in the way of a receipt**: when the open folder was deleted before the scan is stored, the receipt is saved without one (rule 18), checked in the same transaction as the save. No folder name can make an import leave out a receipt or an export fail.
- **A name has one stored form** (one line of valid text, trimmed, not empty) and is compared in one way, upper and lower case alike. Creating, renaming, export and import all use it.
- **Deleting a folder never deletes a receipt**: its receipts, those in the trash too, are then in no folder. The database itself makes sure of this.
- **The trash**: a receipt keeps its folder there and comes back to it. Moving to and from the trash still changes only `deleted_at` (rule 7).
- **Moving into a folder is all or none**, and so is its Undo, which brings each receipt back to the folder it was in. `updated_at` stays, as with the trash.

### In the backup (written for the recommended 2 above)

- **Which folder a receipt is in is exported**, because it is the user's own work and cannot be made again from the images.
- **`format_version` 3**: each receipt has the name of its folder or none. Import refuses unknown fields, so this cannot be slipped into version 2.
- **Receipts and folders are read in one transaction**, and the check of the written file compares the folders too (rule 14).
- **Older backups**, versions 1 and 2 and those of Receipt Vault, can still be imported; their receipts are in no folder. An older app refuses the new file with "The file was made by a newer version", before it adds anything.
- **An export always holds every receipt.** ⋮ in an open folder has no Export, which would read as exporting only that folder.

### Import only adds (rule 12)

- A receipt that is added goes into the folder with the name the file says; a folder that is not on the phone is created with it, in one transaction.
- A receipt already on the phone keeps its folder, or none, also when the file says another.
- A folder already on the phone is never renamed or deleted. One that was renamed or deleted since the export comes back under its old name when an added receipt needs it.

### Elsewhere

- **"Report mistake"** leaves out the folder, like the note, because its name is the user's own text. `PRIVACY.md` lists it.
- The archive's `README.txt` and `README.md` describe folders.

### Facts checked

- Code: schema 5 and its migrations; `ArchiveJson` accepts exactly the known fields; import adds a receipt only when its `uuid` is not on the phone and commits one receipt at a time; `ArchiveColumnCoverageTest` and `MistakeReportsTest` fail until every new column is decided. The short messages have no button today.
- Tried in SQLite 3.55: the new column with its link to the folder can be added to a table that has rows; deleting the folder empties the column and keeps receipts and pages.

## Tests

- Migration 5 → 6: every row of both tables survives with the same values, `deleted_at` included; every receipt is in no folder; the frozen schema's hash.
- Folders, on the database as the app opens it: create, rename, delete with receipts in the list and in the trash; names that differ only in case, spaces or a broken character; moving several from different folders, Undo, a failure in the middle, 2,000 at once.
- A scan and photos into an open folder: also after a killed process, from a search, and when the folder is gone by then.
- The trash: into it, out of it, deleted permanently; the folder stays.
- Backup: a round trip with folders and receipts in the trash; a folder renamed or deleted during an export; a committed version 3 file; the committed files of versions 1 and 2 and Receipt Vault still import.
- Import: into an empty phone; a folder with the same name; one renamed or deleted since; a receipt already there in another folder; Cancel in the middle.
- "Select all" in a folder and in "No folder" takes only what shows. A report holds no folder name.
- End-to-end: the update over the previous release keeps every receipt; export, import, and the folders are back.
- Screenshots of every new state, light and dark, also at 200 % font size.

## Manual test on device

In "Echinos Debug":

1. Create a folder, open it and scan a receipt. It is in the folder.
