# Roadmap

Each step is one PR. A new session picks up a step in progress from the open PRs (`gh pr list`), the step branches (`git branch -r`) and the first line of the step's plan, which says whether the owner has approved it.

## Done

- [x] **① Skeleton** (PR #1)
- [x] **①b Fixed release-style signing key** (PR #2)
- [x] **② Scan + save** (PR #3)
- [x] **③ Detail / notes / delete** (PR #4)
- [x] **③a Gallery import** (PR #5)
- [x] **③c Trash** (PR #6)
- [x] **④ ZIP export / restore (SAF)** (PR #7)
- [x] **License** (PR #9)
- [x] **④b UI polish** (PR #10)
- [x] **④c Share a receipt** (PR #11)
- [x] **④f Simplify** (PR #15)
- [x] **Whole-codebase `/simplify`** (PR #20)
- [x] **⑤ Background OCR + line reconstruction** (PR #21)
- [x] **⑥ Merchant / date / total extraction + manual correction** (PR #22)
- [x] **⑦ Search and filters** (shop name, note, amount and text; by date and price) (PR #26)
- [x] **Very long images** (PR #29)
- [x] **Keeping the receipts when uninstalling** (PR #29)
- [x] **Smaller APK** (PR #30)
- [x] **New name Echinos and new application id** (PR #31)
- [x] **Text recognition reads what the user is looking at first** (PR #32)
- [x] **No hidden receipt details** (the panel shows the whole note and no longer opens) (PR #33)
- [x] **End-to-end tests** (a part of CI, in emulators) (PR #34)
- [x] **Diagnostics button** ("Report mistake": a mail the user sends from their own mail app) (PR #35)
- [x] **Automatic updates** (PR #36)

## Next

- [ ] **Multi-select** (long-press receipts in the list and move them to the trash together, after a question that names the receipt and page counts, as for one receipt) — needs a plan
- [ ] **Folders** (the user sorts receipts into folders for whatever they like, for example to keep personal receipts apart from those to be reimbursed; the app only offers the folders and sets no purpose) — needs a plan; its UX is designed together with multi-select
