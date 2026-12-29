#!/bin/sh
set -eu
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
jdk=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
g++ -std=c++17 -O2 -Wall -Wextra -shared -fPIC -I"$jdk/include" -I"$jdk/include/linux" \
    app/src/main/cpp/codec.cpp $(pkg-config --cflags --libs opus) -o "$dir/libpurv.so"
javac -d "$dir" tools/OpusEncoder.java
java -ea -Djava.library.path="$dir" -cp "$dir" dev.purv.recording.OpusEncoder
