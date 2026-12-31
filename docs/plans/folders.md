Draft — not approved

# Folders

The user sorts receipts into folders for whatever they like; the app only offers them. Built after [Multi-select](multi-select.md) and designed together with it, in the same debate. The drawings are in `docs/plans/folders/`, each `-light` and `-dark`; `a` and `b` are the one point on which the two designs still differ.

## What changes for the owner

- **A receipt is in one folder or in none.** No folders in folders. An empty folder stays, because one like "To reimburse" is empty again and again.
- **The main list still shows every receipt**, with its folder as a small grey line (`1a-list`, `1b-list`). Without folders nothing looks different, apart from "New folder" in ⋮ and "Move to folder" while selecting.
- **The row of folders** stands above Photos and Scan, in alphabetical order, with "No folder" last, which shows what is not sorted yet.
- **An open folder is a place of its own**: "← To reimburse", the same list, search, and ⋮ with "Rename folder" and "Delete folder" (no ⋮ in "No folder"). Back leads to the main list.

| | a (`2a-folder`) | b (`2b-folder`) |
|---|---|---|
| The row inside an open folder | stays, with "All" first and the open folder tinted | gone |
| For it | another folder is one tap away, and right above Scan it shows where a scan goes | more room for the list; at 200 % font size this counts most (`2a-large-font`, `2b-large-font`) |
| Removing the folder's filter in a search | also leaves the folder | only widens the search; ending it leads back to the folder |

- **Scan and Photos in an open folder** put the receipt into it. So does a scan started from a search in it. The open folder stays when Android stops the app behind the scanner, and closes when the app is removed from Recents.
- **An empty folder (`6-empty`)** says how to fill it, which also teaches the long press.
- **Moving (`3-selecting`, `4-sheet`)**: "Move to folder" beside "Move to trash" opens the list of folders, with "New folder" first. One tap moves, without a question. The message has "Undo" (`5-undo`), because a folder, unlike the trash, is no way back to where the receipts were.
- **On the receipt screen (`7-receipt`)** a line in the panel shows the folder and changes it. In the trash it is only text.
- **Searching (`8-search`)**: the folder is one more filter. A search opened in a folder starts with it.
- **Rename and delete**: two folders cannot have the same name. "Delete folder?" says "Its 12 receipts stay, without a folder."

## Data safety

### On the phone

- **Schema version 6**: a new table `folders` (`id`, `name`) and a new column `folder_id` on the receipts, empty for every existing receipt. Nothing that is stored today changes, and the database files are copied before the upgrade as always.
- **The receipts table is only extended, never rebuilt**: rebuilding it can delete every page row along with it, because pages go when their receipt goes (tried).
- **Rule 8 in `docs/CONSTRAINTS.md` needs the owner**: it allows only a new column or a table rebuild, and a new table is neither. Adding an empty table touches no receipt.
- **A save never fails because of a folder**: when the open folder was deleted before the scan is stored, the receipt is saved without one (rule 18).
- **Deleting a folder never deletes a receipt**: its receipts, those in the trash too, are then in no folder. The database itself makes sure of this.
- **The trash**: a receipt keeps its folder there and comes back to it. Moving to and from the trash still changes only `deleted_at` (rule 7).
- **Moving into a folder is all or none**, and so is its Undo, which brings each receipt back to the folder it was in. `updated_at` stays, as with the trash.

### In the backup

- **Folders are exported**, because they are the user's own work and cannot be made again from the images.
- **`format_version` 3**: `receipts.json` gets the list of all folders, the empty ones too, and each receipt the name of its folder or none. Import refuses unknown fields, so this cannot be slipped into version 2.
- **Older backups**, versions 1 and 2 and those of Receipt Vault, can still be imported; their receipts are in no folder. An older app refuses the new file with "The file was made by a newer version", before it adds anything.
- **An export always holds every receipt.** ⋮ in an open folder has no Export, which would read as exporting only that folder.

### Import only adds (rule 12)

- A receipt that is added goes into the folder with the name the file says; a folder that is not on the phone is created, the file's empty ones too. The receipt and its folder are stored in one transaction.
- A receipt already on the phone keeps its folder, or none, also when the file says another.
- A folder already on the phone is never renamed or deleted. One that was renamed or deleted since the export comes back under its old name.

### Elsewhere

- **"Report mistake"** leaves out the folder, like the note, because its name is the user's own text. `PRIVACY.md` lists it.
- The archive's `README.txt` and `README.md` describe folders.

### Facts checked

- Code: schema 5 and its migrations; `ArchiveJson` accepts exactly the known fields; import adds a receipt only when its `uuid` is not on the phone and commits one receipt at a time; `ArchiveColumnCoverageTest` and `MistakeReportsTest` fail until every new column is decided. The short messages have no button today.
- Tried in SQLite 3.55: the new column with its link to the folder can be added to a table that has rows; deleting the folder empties the column and keeps receipts and pages. Dropping the receipts table, as a rebuild does, deleted all page rows while foreign keys were on. The migration test repeats the first two on Android's own SQLite.

## Tests

- Migration 5 → 6: every row of both tables survives with the same values, `deleted_at` included; every receipt is in no folder; the frozen schema's hash.
- Folders: create, rename, delete with receipts in the list and in the trash; the same name twice; moving several from different folders, Undo, a failure in the middle.
- A scan and photos into an open folder: also after a killed process, from a search, and when the folder is gone by then.
- The trash: into it, out of it, deleted permanently; the folder stays.
- Backup: a round trip with folders, an empty one and receipts in the trash; a committed version 3 file; the committed files of versions 1 and 2 and Receipt Vault still import; a file whose receipt names a folder missing from its list is refused as damaged.
- Import: into an empty phone; a folder with the same name; one renamed or deleted since; a receipt already there in another folder; Cancel in the middle.
- "Select all" in a folder and in "No folder" takes only what shows. A report holds no folder name.
- End-to-end: the update over the previous release keeps every receipt; export, import, and the folders are back.
- Screenshots of every new state, light and dark, also at 200 % font size.

## Manual test on device

1. Install the linked build over "Echinos Debug" and open it. The list and the trash still hold the receipts, and an image opens.
2. Create a folder, open it and scan a receipt. It is in the folder.
