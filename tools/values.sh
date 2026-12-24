#!/bin/sh
# Computes every value the tests compare with from the iOS source at $1: the
# step after port/ios-ref has moved. Runs swift and swiftc one after the other,
# needs a Mac, no simulator, and about a gigabyte. Names what failed.
#
#   tools/values.sh <iOS checkout at the commit in port/ios-ref>
set -u
cd "$(dirname "$0")/.."
ios="$(cd "$1" && pwd)"
failed=""
for script in tools/vectors/generate.sh tools/requests/generate.sh tools/overview/generate.sh port/vectors/generate.sh \
    port/vectors/motion.sh port/vectors/texts.sh port/vectors/tokens.sh port/vectors/blocks.sh port/vectors/charts.sh; do
    echo "== $script"
    "$script" "$ios" || failed="$failed $script"
done
[ -z "$failed" ] || { echo "failed:$failed" >&2; exit 1; }
