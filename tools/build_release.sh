#!/usr/bin/env bash
set -euo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
    if gradle "$@" --stacktrace 2>&1 | tee "$log"; then exit 0; fi
    # Only transient repository or network failures merit retrying.
    if [[ "$attempt" == 3 ]] || ! grep -Eiq 'Could not (GET|HEAD)|Read timed out|Connection reset|HTTP (429|5[0-9][0-9])' "$log"; then
        exit 1
    fi
    sleep $((attempt * 15))
done
