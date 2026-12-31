#!/bin/sh
# Fetches Gradle and the build's own plugins before the tests, again when a server does not answer (twice on 27/12/2026 a build ended
# in 12 seconds with "plugin org.jetbrains.compose not found", which was there a minute later). Only this fetching is repeated: a
# test that fails is never run again here.
# ":desktop:help" and not "help", which is every project's: the Android app's needs Android's SDK, and the arm64 Linux has none.
set -u
for wait in 15 45 0; do
    ./gradlew --configure-on-demand -q :desktop:help > /dev/null && exit 0
    [ "$wait" = 0 ] || { echo "the build's plugins did not come: again in $wait s"; sleep "$wait"; }
done
echo "the build's plugins did not come, three times"; exit 1
