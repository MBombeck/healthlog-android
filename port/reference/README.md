# What the iPhone app shows, written down

`trees/<capture>.tsv` holds what the iPhone app has on a screen in the world of its own UI tests: every element VoiceOver finds and every text, with identifier, role, words and frame, in up to four variants. `port/treediff.py` compares our captures with them. The pictures of the iPhone hold Apple's font and symbols, so they never come into this repository.

Until a capture run of the iOS app has been taken in, the folder is empty and nothing is compared.

## Taking a run in

```
python3 port/reference.py import <folder> --ios 1.8.0
python3 port/reference.py list
tools/requests/generate.sh <iOS checkout>      # the same world and moment for Android, see testing/src/main/resources/hermetic
python3 port/treediff.py check <captures of a CI run>
python3 port/treediff.py open <captures of a CI run>
python3 port/treediff.py sheet <captures of a CI run> <folder> /tmp/pairs.html
```

`check` is what CI runs. `open` writes the differences of the day into `open.tsv`: from then on a new one fails, and a settled one has to leave the list. What is meant to differ goes into `accepted.tsv` with a reason; `*` stands for any text in its first four columns.

`pairs.tsv` names a capture of ours whose counterpart has another name, or is a part of a longer page: `from` and `to` are the identifiers or words of the elements where the part begins and where the next one begins.

## The form of a run

```
<folder>/
  bundle.json                       {"ios": "1.8.0", "width": 402, "height": 874, "scale": 3, "moment": "2027-01-10T08:41:00Z"}
  english-dark/<capture>.png        the picture, at the size of the screen
  english-dark/<capture>.json       the tree
  german-light/…  korean-light/…  german-largest/…
```

A tree is `{"moment": …, "textSize": …, "elements": [node]}`, a node

```json
{"id": "medications.card.lis", "role": "button", "label": "Lisinopril 10 mg", "value": "", "frame": {"x": 16, "y": 136, "width": 370, "height": 174}, "enabled": true, "selected": false, "children": []}
```

The importer also takes what comes close: `identifier` for `id`, the number or the name of an `XCUIElement.ElementType` as role, a frame as four numbers or as `[[x, y], [w, h]]`, a flat list without children, other folder names that say the language and "dark" or "light", and a `.txt` with the `debugDescription` of the app. `CaptureTree.swift` writes exactly this form.

Three things make a run more useful:

- **A phone of 402 x 874 points** (iPhone 17 or 17 Pro). Our captures have that size, and frames are only compared at the same width.
- **`accessibility1` as the largest text size** (`UICTContentSizeCategoryAccessibilityM`). Android ends at 200 %, which is that size. At any larger one words, roles and order still count, places do not.
- **The moment of each picture.** The world of the UI tests is dated from the clock, and our side is set to the same moment.
