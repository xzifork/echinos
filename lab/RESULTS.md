# Results so far

What was measured and tried, so that nobody tries it twice. The raw results of each test are in `receipt-photos/results/`. Add every new test here, also one that failed.

## With the present answers

Right values in %, every letter must be right. The total score is for orientation; the single photos that got better or worse, and why, are what counts.

| Test | Photos | Name | Total | Date | |
|---|---|---|---|---|---|
| Version 0.2.0 (on the words read by 0.2.1) | 3,115 | 46.4 | 82.6 | 74.8 | |
| Version 0.2.1 | 3,115 | 50.8 | 84.1 | 80.6 | against 0.2.0, 10 right values became wrong |
| 0.2.1 with new rules for the name | 3,115 | 57.5 | 84.1 | 80.6 | 207 names became right, none wrong; half of the gain is hotels. On shops not used for choosing the rules, about 9 in 3,000 became wrong |
| 0.2.1 / with the new rules for the name | 200 new, set 1 | 62.8 / 66.3 | 79.0 | 91.0 | names 7 better, 0 worse |
| 0.2.1 / with the new rules for the name | 200 new, set 2 | 63.9 / 66.0 | 83.8 | 91.8 | names 6 better, 1 worse: a name with its branch number behind it was refused as a row with a labelled number |
| Fixes for the errors seen in set 1, on top | set 1, set 2, 3,115 | | | | better / worse: 21 / 0, **2 / 0**, 25 / 0. Written while looking at set 1; on unseen photos only O/0 in names and stuck date characters helped (one photo each) |
| The same, photos also read squeezed to 75, 60 and 50 % of their height | 2,877 | 56.1 | 85.3 | 79.6 | right in at least one of the four readings: 65.0 / 90.0 / 84.5. Majority of the four: names 117 better, 44 worse; totals 66 / 51; dates 79 / 9 |
| New rules for name, date and total together, against 0.2.1 | 3,115 | 57.3 | 84.9 | 82.9 | 202 / 24 / 71 better, nothing right became wrong; 5 dates that were empty are now wrong |
| | set 1 | 66.3 | 79.0 | 93.0 | 7 / 0 / 4 better, 0 worse |
| | set 2 | 66.0 | 83.8 | 92.9 | 6 / 0 / 2 better, 1 name worse (as above) |
| The same, and tall rows (letters 2.6 times as high as wide) read once more at half height | 3,115 | 58.2 | 85.5 | 83.0 | the reading alone: names 31 better, 2 worse; totals 20 / 0; dates 4 / 0, 1 empty date became wrong. 18 % of the photos are read again, 20 % more time |
| | set 1 | 67.3 | 78.5 | 93.0 | names 9 better, totals 1 worse (9.29 became 10.00, both with "?"), dates 4 better |
| | set 2 | 67.5 | 84.8 | 93.4 | 9 / 2 / 3 better, 1 name worse (as above) |
| The same reading, all rules written anew (version 9, in the app), against the rules of 0.2.1 on the same words | 3,115 | 60.6 | 86.0 | 83.9 | 299 / 39 / 97 better. Worse: 3 names that were empty (a person, a misread label, the words behind "Store:"), 14 empty dates are now wrong, with "?". Of the totals that stayed the same, 94 right ones lost their "?" and 13 right ones got one (all sets but the unseen half) |
| | set 1 | 69.4 | 81.5 | 94.0 | 12 / 6 / 6 better, 1 missing date became wrong, with "?" |
| | set 2 | 69.1 | 84.8 | 93.9 | 9 / 0 / 4 better, 1 missing date became wrong, with "?" |
| | set 3, half seen | 56.7 | 87.3 | 87.0 | 30 / 11 / 15 better, 1 missing date became wrong, with "?"; 0.2.1: 48.0 / 84.0 / 82.7 |
| | set 3, half never looked at | 59.3 | 83.7 | 85.4 | 22 / 9 / 9 better, 1 name and 1 total worse; 0.2.1: 53.4 / 81.0 / 82.7 |

In the words of 90 of these photos, turned by their orientation, width and height were exchanged; the last five rows are measured with the right ones, as the app now gives them (1 name and 1 date better).

Tried and left out: a chain's name beside other words on the first line that can be a name, in place of the text "McDonald's" (9 names better, 14 worse, 11 of them McDonald's: its name often stands further down, behind a survey or a logo).

Lists and patches: `results/2026-12-27-rules/`. The re-reading of tall rows: `results/2026-12-27-tall/`.

The sets of 200 are mostly ordinary US receipts (`new/1` in `receipt-photos`). Totals that are cut off the photo count as wrong when the app shows a guess with "?": 22 in set 1, 17 in set 2.

Why values are wrong (0.2.1 with the new rules for the name, 3,115 photos; every one was traced):

- Totals, 495: not printed at all 77 (a guess with "?"), a digit misread 53, handwritten 52, nothing usable read 49, a letter or lost point in the amount 34, the column of amounts dropped while building rows 33, the first digit or currency sign misread 32, total word misread or unknown 32, 0.00 on paid hotel bills 32, a payment's minus taken over 19.
- Dates, 600: day first on the paper but read in the phone's order 137, digits lost 68, the row not found by ML Kit 57, a digit misread as another 41, another date preferred 42, handwritten 29, a letter for a digit 28, a slashed zero read as 8 or 9 28, the month's name misread 26, before 2000 24, "Nov12'16" read as "Nov 1216" 20.

Not built: reading a photo again when the date or total is missing or marked and taking only that value: about 59 dates better, 1 worse, 6 empty ones wrong; totals 27 / 0 (missing only) or 42 / 3 (marked as well). It reads a third to a half of the photos again and needs a change of the database.

Tried and left out: taking a dropped column of amounts back (25 better, 3 worse on the 3,115, but 0 better, 2 worse on set 2); a total at the end of a sentence (11 / 0, 8 of them one chain); a later total as the sum of the amounts between (5 / 1); reading day first whenever the paper looks foreign (107 / 11); level rows for bent paper (1 / 3); one digit repaired from subtotal plus tax (5 / 8).

# With the old answers

Measured with the answers that came with the photos and a lenient count. Several per cent of those answers were wrong, so take the figures as hints and measure again before relying on one.

## Results of step ⑥

On 1,099 photos never used for tuning, of which 198 come from sources that are not in this pack. "Before" is the app before the tuning; the seven last fixes are not in the figures. A total counts only where the answer is not 0 (hotel papers whose balance is paid), a name also when a letter or two differ. "Unmarked" are the values shown without "?".

| | Before | After |
|---|---|---|
| Totals right | 75 % | 82 % |
| Unmarked totals right | 96.0 % | 97.6 % |
| Dates right | 62 % | 66 % |
| Unmarked dates right | 82.8 % | 90.3 % |
| Names right | 64 % | 71 % |

Of 35 unmarked totals that differed from the answer, 22 had a wrong answer. Of 56 such dates, 29 were day-first dates from outside the US.

## Results of the round after 0.2.0

On all 3,115 photos, of which 1,078 are not in this pack: 2,631 have a name, 2,687 a total and 2,192 a date. The rules were tuned on the wrong values of the same photos, so these figures flatter. Counted as in the results of step ⑥ above.

| | 0.2.0 | After |
|---|---|---|
| Totals right | 86 % | 87 % |
| Unmarked totals right | 99.0 % | 99.0 % |
| Dates right | 70 % | 67 % |
| The same, the day of a printed payment or departure counted as right | 76 % | 78 % |
| Unmarked dates right | 93.4 % | 93.6 % |
| Names right | 73 % | 77 % |

The date score drops because hotel and rental papers now show the day of the last payment, or else the departure, while most of their answers are the arrival or the day of printing.

Gained, as photos that became right with each change:

- Names: the kind of shop on the next row 17; a clean copy below a misread logo 17; chains by the list about 50; headings and accents 13; "Cashier#" and the like behind the name 6; "Store:" and "Address:" rows skipped 3.
- Totals: one card's payment on a paper without a total 10; amounts due after a date skipped 8; "Amt. Due" 7; a lost point 6; subtotal plus tax without a total 6; "to pay" in a sentence 4.
- Dates: damaged marks 18, all marked.

Tried and dropped:

- Names: another confidence limit (each lost more than it gained); the first part of a web address (8 right before other rows, but wrong on ordinary papers; none when no other row is a name); the rest of a page-number row before other rows (4 more right, but wrong on ordinary papers; it now counts only when no other row is a name); an e-mail address as proof of a chain (3 right); rules for single shops, such as two letters read before Costco's member number or the operator's name above an airport shop (about 10 more right, but no rule is made for one shop); a letter in ten misread in a chain's slogans and addresses as in its name, "UberX" as Uber (13 more right together, but near misses were taken for the chain).
- Totals: "Amount charged" as a word for the total (0 right, 2 wrong); whole amounts on a paper without decimals (5 right, 4 wrong); the payment less a tax or fee (3 right, one with a wrong minus); columns of charges and payments (2 right, 2 wrong).
- Dates: years of two digits from 90 on as the 1990s (15 right, 2 wrong; such old papers hardly occur in use); a payment row only when its amount was read (11 papers then showed an earlier payment); "Return" as a label for the departure (the latest date covers it); wider patterns for damaged marks (20 right, 21 wrong).

## What was tried in step ⑥

Scores in this part are on 1,374 tuning photos (`dev` and 532 that are not in this pack), of which 1,217 have a total, 915 a date and 1,137 a name.

Kept:

- Enlarging the photo 2x within 12 MP before ML Kit: totals 984 → 1,019. 3x gave 1,007, 4x 1,011.
- Reading pages at least three times as long as wide in overlapping pieces. On the 39 longest, ML Kit found about 6,000 characters in the whole page and 306,000 in the pieces; names 3 → 28 of 38, dates 2 → 14 of 39.
- Repairing misread labels and amounts; a total is marked only when its number was repaired and nothing confirms it.
- A total below the subtotal is replaced by the subtotal plus taxes and tips, unless something was taken off: totals 1,025 → 1,035. Wider conditions broke 4 to 25 right ones.
- Shop name: rows whose mean ML Kit confidence is below 0.45 are left out (flat from 0.42 to 0.5): right 675 → 695, wrong 423 → 387.
- Dates are marked on stay and rental papers with several dates, or when only an expiry date is printed: unmarked ones 617 of 715 right → 553 of 603.

Rejected:

- Shop name scored by the address or phone below it: 665 → 630. By text height: as many worse as better. A list of 93 chains, or a name printed twice: no gain or worse.
- Totals: letters inside numbers ("$1O2.00"), letters for the last decimal, item sums as proof: 0 or ±1.
- Dates by purpose ("Transaction date" first): no change. ML Kit's confidence for totals or dates: useless.
- Sharpening, contrast, levelling, reading twice and voting: no gain, or 40 % more readings.

What is left is mostly text that ML Kit misreads or does not find, and names printed as logos.
