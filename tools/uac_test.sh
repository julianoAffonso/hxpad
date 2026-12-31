#!/bin/sh
# The native USB audio (app/src/main/cpp/uac.c) against a made-up unit, on this computer: tools/uac_test.sh
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
flags="-std=gnu11 -g -Wall -Wextra -Werror -fsanitize=address,undefined -fno-sanitize-recover=all -Iapp/src/test/cpp -Iapp/src/main/cpp"
${CC:-cc} $flags -include app/src/test/cpp/fake_os.h -c app/src/main/cpp/uac.c -o "$out/uac.o"
${CC:-cc} $flags app/src/test/cpp/uac_test.c "$out/uac.o" -lm -o "$out/uac_test"
"$out/uac_test"
