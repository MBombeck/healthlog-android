#!/bin/bash
# Runs every line of its input as a command and fails at the end if one of them
# did: one push reports everything that is wrong.
failed=0
while read -r line; do
    [ -n "$line" ] || continue
    echo "::group::$line"
    if bash -c "$line" < /dev/null; then
        echo "::endgroup::"
    else
        echo "::endgroup::"
        echo "::error::found something: $line"
        failed=1
    fi
done
exit $failed
