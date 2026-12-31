Draft — not approved

# Folders

The user sorts receipts into folders for whatever they like. The app only offers the folders. Built after [Multi-select](multi-select.md) and designed together with it; how it looks and works comes from the same debate. This draft says what storing folders means.

## What changes for the owner

To come from the debate. Three of its answers decide what is stored:

| Question | What it means for storing |
|---|---|
| Is a receipt in one folder or in several? | One: a new column on the receipt. Several: a table of its own for "receipt X is in folder Y", and a list of folders per receipt in the backup. |
| Does an empty folder stay? | If it stays, folders need a table of their own. If not, the folder's name on the receipt is enough. |
| Can folders stand in folders? | Then each folder also stores the one it is in, and import has to put the tree together. |

**Assumed below**: one folder or none for each receipt, an empty folder stays, no folders in folders. One folder is what the word means elsewhere, and a folder "to be reimbursed" is empty again and again. Every receipt that exists today starts in no folder.

## Data safety

### On the phone

- **Schema version 6**: a new table `folders` (`id`, `name`) and a new column `folder_id` on the receipts, empty for every existing receipt. Nothing that is stored today changes, and the database files are copied before the upgrade as always.
- **The receipts table is only extended, never rebuilt**: rebuilding it can delete every page row along with it, because pages go when their receipt goes (tried).
- **Rule 8 in `docs/CONSTRAINTS.md` needs the owner**: it allows only a new column or a table rebuild, and a new table is neither. Adding an empty table touches no receipt.
- **Deleting a folder never deletes a receipt**: its receipts, those in the trash too, are then in no folder. The database itself makes sure of this.
- **The trash**: a receipt keeps its folder there and comes back to it. Moving to and from the trash still changes only `deleted_at` (rule 7).
- **Two folders never have the same name**, because nobody could tell them apart, and import finds a folder by its name.
- **Moving several receipts into a folder** is all or none, like moving them to the trash. It is not a change of the receipt's content, so `updated_at` stays, as with the trash.

### In the backup

- **Folders are exported**, because they are the user's own work and cannot be made again from the images.
- **`format_version` 3**: `receipts.json` gets the list of all folders, the empty ones too, and each receipt the name of its folder or none. Import refuses unknown fields, so this cannot be slipped into version 2.
- **Older backups**, versions 1 and 2 and those of Receipt Vault, can still be imported; their receipts are in no folder. An older app refuses the new file with "The file was made by a newer version", before it adds anything.
- **An export always holds every receipt**, whichever folder is open.

### Import only adds (rule 12)

- A receipt that is added goes into the folder with the name the file says; a folder that is not on the phone is created. The receipt and its folder are stored in one transaction.
- A receipt already on the phone keeps its folder, or none, also when the file says another.
- A folder already on the phone is never renamed or deleted. One that was renamed or deleted since the export therefore comes back under its old name when the file has receipts to add to it; receipts already in the renamed folder stay there.
- Empty folders of the file are created too.

### Elsewhere

- **"Report mistake"** leaves out the folder, like the note, because its name is the user's own text. `PRIVACY.md` lists it.
- The archive's `README.txt` and `README.md` describe folders.

### Facts checked

- Code: schema 5 and its migrations; `ArchiveJson` accepts exactly the known fields; import adds a receipt only when its `uuid` is not on the phone and commits one receipt at a time; `ArchiveColumnCoverageTest` and `MistakeReportsTest` fail until every new column is decided.
- Tried in SQLite 3.55: the new column with its link to the folder can be added to a table that has rows; deleting the folder empties the column and keeps receipts and pages. Dropping the receipts table, as a rebuild does, deleted all page rows while foreign keys were on. The migration test repeats the first two on Android's own SQLite.

## Tests

- Migration 5 → 6: every row of both tables survives with the same values, `deleted_at` included; every receipt is in no folder; the frozen schema's hash.
- Folders: create, rename, delete with receipts in the list and in the trash; the same name twice; moving several, with a failure in the middle.
- The trash: into it, out of it, deleted permanently; the folder stays.
- Backup: a round trip with folders, an empty one and receipts in the trash; a committed version 3 file; the committed files of versions 1 and 2 and Receipt Vault still import; a file whose receipt names a folder missing from its list is refused as damaged.
- Import: into an empty phone; a folder with the same name; one renamed or deleted since; a receipt already there in another folder; Cancel in the middle.
- A report holds no folder name.
- End-to-end: the update over the previous release keeps every receipt; export, import, and the folders are back.
- Screenshots of every new state, light and dark, also at 200 % font size.

## Manual test on device

1. Install the linked build over "Echinos Debug" and open it. The list and the trash still hold the receipts, and an image opens.

More only if the design needs a real phone.
