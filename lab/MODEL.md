# Notes for training the real model

What was agreed or found while testing whether a small model is worth it. The owner trains the real model; the study itself is in `receipt-photos` and need not be kept as a base. The figures are in `RESULTS.md`.

## What the study found (names only, 27 December 2026)

Scored on shops that were not trained on. "?" is set so that about 10 % of the photos show a wrong name without it. Details: `results/2026-12-27-small-model/report.md` in `receipt-photos`.

| % of 2,486 photos | Right without "?" | Right in all | Size (int8) |
|---|---|---|---|
| Rules of 0.2.1 | 22 | 50.4 | |
| Boosted trees on plain features (place, size, confidence, the rules' choice), no text model | 40 | 55.3 | under 2 MB |
| Rules choose, the same trees only set "?" | 37 | 50.4 | under 2 MB |
| BERT-tiny / mini / small | 31 / 34 / 37 | 49.5 / 51.7 / 53.4 | 5 / 12 / 29 MB |

- A model hardly chooses better, but it knows much better which names are doubtful. The 200 new photos show the same: 28 % right without "?" with the rules, 54 to 57 % with BERT-small or the trees.
- In only 64 % of the photos does the right name stand in one row or two rows below each other. The rest is misread or not printed, and no choosing helps there.
- Twice as many photos gave about 1 point more right names. Models used as published, without training, did worse than the rules (SQuAD2 MiniLM 36 %, Qwen3-0.6B 43 %).
- Untested: the new rules for the name together with the trees' "?"; totals and dates; the time on a phone.

## What the model should do

- Shop name, total and date together, one model.
- The model chooses; code does the arithmetic (subtotal + tax = total) and turns the printed date into a date.
- Unsure: read the photo again in another way; still unsure: show the value with "?", never leave it out.
- Compare three set-ups: rules only, model only, model with a little code.

## Data

- The answers in `truth.json` were read anew from every photo. The answers that came with the data sets are not usable: 4 to 12 % differ.
- The spread of the training photos over the kinds of receipts: `README.md`, "Checking a change".
- Worth trying before more photos: add misreadings like those of ML Kit (M as K or H) to the training text; learn from receipt text without answers first; let a large model write answers for new photos, with samples checked.

## Tests

- Split by shop, never by photo, or the model scores by knowing shops by heart.
- Two tests. For everyday comparison: shops held back from the same photos. For the final figure: photos from a source that is not used for training at all, best the ones scanned with the app itself (they stay on the owner's computer and are never uploaded). A test from the same pool flatters.
- The photos of the final test are used neither for training nor for choosing settings.
- The sealed half of `new/2` is no clean final test once the other half is trained on: 40 of its 43 sources are in both halves, and so are the shops of about half the sealed photos. For a final test, train on neither half.
- The rules were tuned on all present photos, so a comparison on them favours the rules.
- Keep the way of scoring (`score.py`); after a change of the scoring or the test photos, all earlier results must be scored again.
- About 600 photos give a figure to about ±4 points, 3,000 to about ±2. Repeat a training with other seeds before believing a small difference.
- The total score is for orientation. Look at the single photos that became wrong and find the cause of each.

## Training

- Watch the score on unseen shops after every pass, not only the loss: BERT-tiny was best after 2 passes in the first trial and then got worse while the loss went on falling (overfitting). Stop early and keep the best pass.
- Times on GitHub's free machines, per training: tiny about 5 minutes, mini 11 to 17, small 14 to 28. The private repository has a monthly allowance; never train in the public one, part of the data has no clear license.
