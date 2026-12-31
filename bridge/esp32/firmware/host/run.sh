#!/bin/sh
# The firmware's protocol and USB parts, compiled for this computer with ESP-IDF's own mbedTLS and a unit that is not one
# (fake_usb.c), and the app's side (core's NetLink, BoardTest) run against it. Also the diagnostic mode, both answers.
# Needs IDF_PATH (ESP-IDF 5.5), cmake, ninja and a JDK. Nothing leaves the loopback.
#     IDF_PATH=~/esp/esp-idf bridge/esp32/firmware/host/run.sh [folder to build in]
set -eu
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../../../.." && pwd)
out=${1:-$here/build}
: "${IDF_PATH:?set IDF_PATH to ESP-IDF 5.5}"
mkdir -p "$out"
tls="$IDF_PATH/components/mbedtls/mbedtls"
if [ ! -f "$out/mbedtls/library/libmbedtls.a" ]; then
    cmake -S "$tls" -B "$out/mbedtls" -G Ninja -DENABLE_PROGRAMS=OFF -DENABLE_TESTING=OFF -DMBEDTLS_FATAL_WARNINGS=OFF \
        -DCMAKE_C_FLAGS="-DMBEDTLS_USER_CONFIG_FILE='\"$here/mbedtls_user_config.h\"'" >"$out/mbedtls.log" 2>&1
    nice ninja -C "$out/mbedtls" -j4 >>"$out/mbedtls.log" 2>&1
fi
main="$here/../main"
# the socket functions are the board's (ESP-IDF's port), not mbedTLS's own: on a socket with a receive timeout the two differ
nice cc -g -O1 -Wall -Wno-unused-function -fsanitize=address,undefined -DHXB_PORT=14246 -DHXB_BIND=INADDR_LOOPBACK \
    -DMBEDTLS_USER_CONFIG_FILE="\"$here/mbedtls_user_config.h\"" -I"$here/include" -I"$main" -I"$tls/include" \
    "$here/host_main.c" "$here/shim.c" "$here/fake_usb.c" \
    "$IDF_PATH/components/mbedtls/port/net_sockets.c" \
    "$main/bridge.c" "$main/wire.c" "$main/pairing.c" "$main/tls_identity.c" "$main/usb_link.c" "$main/diag.c" \
    "$out/mbedtls/library/libmbedtls.a" "$out/mbedtls/library/libmbedx509.a" "$out/mbedtls/library/libmbedcrypto.a" -lpthread -o "$out/board"

for mute in "" 1; do
    env ${mute:+HXB_MUTE=1} "$out/board" --diag 2>"$out/diag$mute.log" & pid=$!
    sleep 6; kill $pid; wait $pid 2>/dev/null || true
    want=YES; [ -n "$mute" ] && want=NO
    grep -q "enumerated=YES answered=$want" "$out/diag$mute.log" || { echo "diagnostic: no answered=$want, see $out/diag$mute.log"; exit 1; }
    echo "diagnostic: $(grep RESULT "$out/diag$mute.log" | tail -1)"
done

code=0123456789ABCDEFGHJKMNPQR
HXB_CODE=$code "$out/board" 2>"$out/board.log" & pid=$!
trap 'kill $pid 2>/dev/null || true' EXIT
sleep 2
cd "$repo"
HXPAD_BOARD=127.0.0.1:14246 HXPAD_BOARD_CODE=$code HXPAD_BOARD_FAKE=1 HXPAD_BOARD_DIAG="$out/diag.log" ANDROID_HOME=${ANDROID_HOME:-$HOME/Library/Android/sdk} \
    nice ./gradlew --offline --max-workers=4 -q :core:test --tests br.app.hxpad.core.BoardTest --rerun
report=core/build/test-results/test/TEST-br.app.hxpad.core.BoardTest.xml
head -2 "$report" | tail -1
