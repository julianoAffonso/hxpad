#!/bin/sh
# Double-click: opens Terminal and starts the Bridge, so its address and pairing code can be seen. Ctrl-C stops it.
cd "$(dirname "$0")" || exit 1
"./HXpad Bridge.app/Contents/MacOS/HXpad Bridge"
echo
echo "The Bridge stopped. You can close this window."
