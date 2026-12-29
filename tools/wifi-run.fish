#!/usr/bin/env fish
set -l root (realpath (dirname (status filename))/..)
cd "$root"; or exit 1
source tools/flutter-env.fish
echo 'On the phone, open Wireless debugging > Pair device with pairing code.'
read -P 'IP address:port from the pairing popup (Enter if already paired): ' pairing
if test -n "$pairing"
    adb pair "$pairing"; or exit 1
end
echo 'Return to the main Wireless debugging screen. Its port is usually different.'
read -P 'IP address:port from the main screen: ' target
if not string match -qr '^[0-9.]+:[0-9]+$' -- "$target"
    echo 'Enter the IPv4 address and port together, for example 192.168.1.20:41235.'
    exit 1
end
adb connect "$target"; or exit 1
if test "$(adb -s "$target" get-state)" != device
    adb devices -l
    echo 'Connection failed. Check the main screen port and use the same non-guest Wi-Fi network.'
    exit 1
end
flutter run -d "$target"
