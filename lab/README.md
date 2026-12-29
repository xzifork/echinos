# Testing how receipts are read

A change to how receipts are read is measured on 3,115 public photos. Here are the programs and what was learned; the data (photos, the text read from them, the right answers, raw results) is in the private repository `xzifork/receipt-photos`, because part of the photos has no clear license. Not part of the app or of its checks.

- `RESULTS.md`: what was measured and tried.
- `ANSWERS.md`: how the right answers are written.
- `MODEL.md`: notes for training a small model.

Never add the owner's own receipts to either repository.

## Scoring a change to the rules

Add `xzifork/receipt-photos` to the session (`add_repo`) and fetch it without the photos:

```bash
git clone --filter=blob:none --no-checkout https://github.com/xzifork/receipt-photos /home/user/receipt-photos
cd /home/user/receipt-photos && git sparse-checkout set --no-cone '/words/' '/truth.json' && git checkout main
```

Then, with the libraries of an earlier Gradle build of the app, about a minute for each version:

```bash
bash lab/run.sh OLD_CHECKOUT old.txt /home/user/receipt-photos/words
bash lab/run.sh . new.txt /home/user/receipt-photos/words
python3 lab/score.py new.txt
python3 lab/diff.py old.txt new.txt
```

The 400 newer photos are in `new/1/`: point `RECEIPT_PHOTOS` at a folder with their `truth.json`. Fixes found by looking at some photos must be tested on others: of 21 values gained on the photos looked at, 2 were gained on the next 200.

New photos come only from sources not used before; every source used is listed in `sources/used.md` of the private repository.

`score.py` counts a value as right only when every letter is. `diff.py` lists every photo that got worse: look at each one.

## Reading the photos again

A change to what happens before the rules (preparing the image, the ML Kit version) needs new words. `gh workflow run lab.yml --ref <branch>` downloads the photos with a clear license (`ids.txt`, `fetch.py`) and reads them with the app in an emulator; each artifact holds the `.words` of a part of them (kept one day, public). The other photos must not be read in this repository.

| In `ids.txt` | Source (MIT license) |
|---|---|
| `rb/` | [T0rl/ReceiptBench](https://huggingface.co/datasets/T0rl/ReceiptBench) |
| `dj/` | [docjay131/receipts-ocr-dataset](https://huggingface.co/datasets/docjay131/receipts-ocr-dataset) |
| `ee/` | [ExpressExpense.com](https://expressexpense.com/blog/free-receipt-images-ocr-machine-learning-dataset/) |
