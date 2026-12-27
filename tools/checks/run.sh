#!/usr/bin/env bash
# Compiles the app against stand-in Android classes and runs every check. Needs JDK 17+ and Python 3 with cryptography.
# Screenshots of every layout land in build/checks/shots. Exits with an error if a check fails.
set -euo pipefail
cd "$(dirname "$0")/../.."
out=build/checks; rm -rf "$out"; mkdir -p "$out/classes" "$out/shots"
javac -nowarn -encoding UTF-8 -d "$out/classes" \
  $(find tools/checks/stub tools/checks/test app/src/main/java -name '*.java')
if command -v gcc >/dev/null && [ -n "${JAVA_HOME:-}" ]; then
  gcc -std=gnu11 -Wall -Wextra -Werror -fsyntax-only -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" app/src/main/jni/padlink.c
fi
python3 tools/checks/fake_server.py > "$out/server.log" 2>&1 &
server=$!
trap 'kill $server 2>/dev/null || true' EXIT
sleep 1
java -Djava.awt.headless=true -Dshots="$out/shots" -cp "$out/classes" io.github.padlink.T 654321 | tee "$out/app.log"
grep -q "Mouse move 40,-25" "$out/server.log" && grep -q "Key 04 scan 1E down" "$out/server.log"
grep -q "Connected: Fake Bluetooth as Xbox 360" "$out/server.log" && grep -q "Xbox NORTH  LT0 RT99 L(1234,0)" "$out/server.log"
grep -q "Disconnected: Fake Bluetooth" "$out/server.log"
! grep -q "Key 0B" "$out/server.log"   # typed by a guest
python3 tools/checks/net_test.py
PYTHONDONTWRITEBYTECODE=1 PYTHONPATH=server python3 - "$out/app.log" <<'PY'
import sys
import padlink_server as p
keys = next(l for l in open(sys.argv[1]) if l.startswith("KEYS")).split()[1:]
assert len(keys) > 70 and all(int(k) in p.SCAN for k in keys), [k for k in keys if int(k) not in p.SCAN]
assert all(map(p.is_private, ["192.168.1.5", "10.0.0.2", "172.20.1.1", "127.0.0.1", "100.64.0.1", "100.127.255.1"]))
r = {"Action": "Allow", "Active": "TRUE", "Dir": "In", "Protocol": "17", "App": "C:\\a b\\PadLink-PC.exe", "Name": "PadLink"}
me = "c:\\A b\\padlink-pc.exe"
assert p.firewall_open([r], me) and not p.firewall_open([], me) and not p.firewall_open([r], "c:\\other.exe")
assert not p.firewall_open([r, {**r, "Action": "Block", "Name": "x"}], me)
assert p.firewall_open([r, {**r, "Action": "Block", "Protocol": "6"}], me) and not p.firewall_open([{**r, "Active": "FALSE"}], me)
assert not any(map(p.is_private, ["8.8.8.8", "100.128.0.1", "100.63.0.1", "112.198.1.1"]))
PY
echo "All checks passed"
