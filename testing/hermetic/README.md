The answers of the server in the UI tests of the iOS app, read by `HermeticWorld` in `:testing`. All of it is made up by the fixtures of iOS.

- `captures/<capture>/<variant>.json.gz`: what the iPhone got until its picture was taken. `python3 port/reference.py import <folder>` writes them, see port/reference/README.md.
- `sweep.json`: what the fixtures say to every read at one moment, for captures without such a recording. `tools/requests/generate.sh <iOS checkout> world` writes it, see tools/requests/README.md.
