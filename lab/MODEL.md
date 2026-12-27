# Notes for training the real model

What was agreed or found while testing whether a small model is worth it. The owner trains the real model; the study itself is in `receipt-photos` and need not be kept as a base. The figures are in `RESULTS.md`.

## What the model should do

- Shop name, total and date together, one model.
- The model chooses; code does the arithmetic (subtotal + tax = total) and turns the printed date into a date.
- Unsure: read the photo again in another way; still unsure: show the value with "?", never leave it out.
- Compare three set-ups: rules only, model only, model with a little code.

## Data

- The answers in `truth.json` were read anew from every photo. The answers that came with the data sets are not usable: 4 to 12 % differ.
- Training photos should be spread over the kinds of receipts about as ordinary people get them in person. The present ones hold too many hotel bills.
- Worth trying before more photos: add misreadings like those of ML Kit (M as K or H) to the training text; learn from receipt text without answers first; let a large model write answers for new photos, with samples checked.

## Tests

- Split by shop, never by photo, or the model scores by knowing shops by heart.
- Two tests. For everyday comparison: shops held back from the same photos. For the final figure: photos from a source that is not used for training at all, best the ones scanned with the app itself (they stay on the owner's computer and are never uploaded). A test from the same pool flatters.
- The photos of the final test are used neither for training nor for choosing settings.
- The rules were tuned on all present photos, so a comparison on them favours the rules.
- Keep the way of scoring (`score.py`); after a change of the scoring or the test photos, all earlier results must be scored again.
- About 600 photos give a figure to about ±4 points, 3,000 to about ±2. Repeat a training with other seeds before believing a small difference.
- The total score is for orientation. Look at the single photos that became wrong and find the cause of each.

## Training

- Watch the score on unseen shops after every pass, not only the loss: BERT-tiny was best after 2 passes in the first trial and then got worse while the loss went on falling (overfitting). Stop early and keep the best pass.
- Times on GitHub's free machines, per training: tiny about 5 minutes, mini 11 to 17, small 14 to 28. The private repository has a monthly allowance; never train in the public one, part of the data has no clear license.
