# What the iPhone app shows, written down

`trees/<capture>.tsv` holds what the iPhone app has on a screen in the world of its own UI tests: every element VoiceOver finds and every text, with identifier, role, words and frame, and every request the app had sent until then, in up to four variants. `port/treediff.py` compares our captures with them. The pictures of the iPhone hold Apple's font and symbols, so they never come into this repository.

Until a capture run of the iOS app has been taken in, the folder is empty and nothing is compared.

## Taking a run in

The sweep of the iOS app writes all of it since 1.8: `HL_SWEEP_RECORD=1`, `HealthLogUITests/Support/ScreenRecord.swift` there.

```
python3 port/reference.py import <folder> --ios 1.8.0
python3 port/reference.py list
gh workflow run CI --ref <branch>                       # draws ours with the answers the iPhone got
python3 port/treediff.py check <captures of that run>
python3 port/treediff.py open <captures of that run>
python3 port/treediff.py sheet <captures of that run> <folder> /tmp/pairs.html
```

`import` also writes `testing/hermetic/captures`: for every capture one of our tests names, the answers the iPhone got before its picture was taken. `HermeticWorld` gives the same ones here, at the same moment. A test that is added later needs the import once more.

`check` is what CI runs. `open` writes the differences of the day into `open.tsv`: from then on a new one fails, and a settled one has to leave the list. What is meant to differ goes into `accepted.tsv` with a reason; `*` stands for any text in its first four columns.

`pairs.tsv` names a capture of ours whose counterpart has another name, or is a part of a longer page: `from` and `to` are the identifiers or words of the elements where the part begins and where the next one begins.

## The form of a run

One folder for each display of the sweep, as `scripts/run-sweep-subset.sh` names them:

```
<folder>/
  iphone/00-meds-top.png            the picture
  iphone/00-meds-top.tree.json      the tree: {"type": "application", "frame": [0, 0, 402, 874], "children": [node]}
  iphone/00-meds-top.http.jsonl     a line for each request since the picture before, with its answer
  iphone-dark/…   iphone-ax5/…      "-dark" and "-ax5" say how it looked
```

The language is not in the name, the requests tell it (`Accept-Language`). Two languages of the same display belong into two folders above: `de/iphone`, `ko/iphone`. `--variant iphone=germanLight` says it for a folder that does not. What is no phone, an iPad or the watch, is left out and named.

The importer also takes what comes close: `<capture>.json` without `.tree`, a `bundle.json` with `ios`, `width`, `height`, `scale`, `moment` and `zone` of the whole run, `{"elements": [node]}` with `moment` and `textSize` beside it, `identifier` for `id`, the number of an `XCUIElement.ElementType` as role, a frame as `{x, y, width, height}` or `[[x, y], [w, h]]`, and a `.txt` with the `debugDescription` of the app.

Three things make a run more useful:

- **A phone of 402 x 874 points** (iPhone 17 or 17 Pro). Our captures have that size, and frames are only compared at the same width.
- **`accessibility1` as the largest text size** (`HL_SWEEP_XXL=1 HL_SWEEP_XXL_SIZE=UICTContentSizeCategoryAccessibilityM`, in a folder called `iphone-ax1`). Android ends at 200 %, which is that size. At any larger one words, roles, order and requests still count, places do not.
- **Files that keep their time** when they are copied (`cp -p`, `rsync -a`): a picture for which nothing new was asked is put to its start of the app by it.
