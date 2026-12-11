#!/usr/bin/env bash
# Smoke test of the actions on a real PowerNukkitX (Bedrock) in Docker: a headless Bedrock player joins over NetherNet, pairs a
# device with `/mcdashboard link`, and the script runs actions over the REST API the way the app does. An action with `output: capture` returns what the console was told;
# the script also checks that the server ran the command (its log, or the answer the player received).
#
# The player is EndPilot (https://github.com/ReallocAll/endpilot, Apache-2.0), a Python SDK for headless Bedrock clients that
# speaks NetherNet, the only transport PowerNukkitX 3 offers (RakNet clients cannot connect). It is pinned to one commit and patched
# in two small ways, because its offline login is written for the official Bedrock server and PowerNukkitX is stricter:
#   - the self-signed login token gets an `xid` claim (the server reads it as the player's id and fails without it);
#   - the client data gets the claims `ClientIsEditorCapable`, `ClientEditorConnectionIntent` and `PartyId`.
# The server also needs `xboxAuth: false` in pnx.yml (the script sets it).
# Needs docker, curl, python3 and a built tree (mvn -B package). Uses throwaway containers named mcd-smoke-* and the docker network
# mcd-smoke-net (no published ports) and removes them at the end.
# Usage: scripts/actions-nukkit-smoke-test.sh [workdir]
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
W=${1:-$(mktemp -d)}
NET=mcd-smoke-net
PNX_API=v1.2.4
ENDPILOT_COMMIT=11eeecd82873958fc6d3f4d75d6ac98b9e9c5f4f
fail=0
cleanup() { for c in mcd-smoke-pnx mcd-smoke-bot; do docker logs $c > "$W/logs-$c.txt" 2>&1 || true; docker rm -f $c >/dev/null 2>&1 || true; done; docker network rm $NET >/dev/null 2>&1 || true; }
trap cleanup EXIT
for c in mcd-smoke-pnx mcd-smoke-bot; do docker rm -f $c >/dev/null 2>&1 || true; done
check() { if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected '$3', got '$2'"; fail=1; fi; }
wait_for() { local end=$((SECONDS+$1)); shift; until "$@" 2>/dev/null; do [ $SECONDS -lt $end ] || return 1; sleep 3; done; }
api() {
  local args=(-s -w '\n%{http_code}' -A 'MCDashboard/1.0.0 (android)' -X "$1")
  [ -n "${TOKEN:-}" ] && args+=(-H "Authorization: Bearer $TOKEN")
  [ -n "${3:-}" ] && args+=(-H 'Content-Type: application/json' -d "$3")
  docker run --rm --network $NET curlimages/curl "${args[@]}" "http://mcd-smoke-pnx:1553$2"
}
status() { printf '%s' "$1" | tail -n1; }
body() { printf '%s' "$1" | sed '$d'; }
jget() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }
run() { docker rm -f mcd-smoke-pnx >/dev/null 2>&1 || true; docker run -d --name mcd-smoke-pnx --network $NET -u "$(id -u):$(id -g)" -e MEMORY=512M -v "$W/pnx:/data" powernukkitx/server:latest >/dev/null; }

mkdir -p "$W"/pnx/plugins
cd "$W"
docker network create $NET >/dev/null 2>&1 || true
cp "$ROOT/nukkit/target/MCDashboard-Nukkit.jar" pnx/plugins/
curl -sfL -o pnx/plugins/PlaceholderAPI.jar "https://github.com/PowerNukkitX-Bundle/PlaceholderAPI/releases/download/$PNX_API/PlaceholderAPI.jar"
docker run --rm -v "$W:/w" alpine rm -rf /w/endpilot # a previous run's bot container wrote files as root
git clone -q https://github.com/ReallocAll/endpilot endpilot
git -C endpilot checkout -q "$ENDPILOT_COMMIT"
python3 - <<'PY'
p = 'endpilot/src/endpilot/authentication.py'
s = open(p).read()
a = '"cpk": _public_key_b64(self.key.public_key()), "xname": self.name, "leguuid": str(self.uuid),'
b = '"CurrentInputMode": 1, "DefaultInputMode": 1,'
assert a in s and b in s, "EndPilot changed: re-check the two patches in scripts/actions-nukkit-smoke-test.sh"
s = s.replace(a, a + '\n            "xid": str(self.uuid.int % 10**16),', 1)
s = s.replace(b, b + '\n            "ClientIsEditorCapable": False, "ClientEditorConnectionIntent": 0, "PartyId": "",', 1)
open(p, 'w').write(s)
PY
cat > endpilot/smoke_bot.py <<'PY'
import asyncio, sys
from endpilot import Bot

async def main():
    bot = Bot("Tester")
    await bot.join_nethernet(sys.argv[1])
    bot.subscribe_text(lambda p: print("TEXT", p.message, flush=True))
    joined = asyncio.Event()
    bot.subscribe_chat(lambda m: joined.set() if m.kind == "join" else None)
    print("SPAWNED", flush=True)
    # A loaded server lets the player in a while after the spawn; a command sent before that is lost.
    await asyncio.wait_for(joined.wait(), 120)
    await asyncio.sleep(2)
    await bot.send_command("mcdashboard link")
    await asyncio.sleep(900)
asyncio.run(main())
PY

run
wait_for 180 test -f pnx/plugins/MCDashboard/config.yml
docker stop mcd-smoke-pnx >/dev/null
sed -i '0,/enabled: false/s//enabled: true/; s/mode: self-signed/mode: off/' pnx/plugins/MCDashboard/config.yml
sed -i '/^actions:/,/^[a-z]/ s/enabled: false/enabled: true/' pnx/plugins/MCDashboard/config.yml
sed -i 's/^  xboxAuth: true/  xboxAuth: false/' pnx/pnx.yml
cat > pnx/plugins/MCDashboard/actions.yml <<'YML'
actions:
  players:
    command: "list"
    output: capture
    permission: mcdashboard.player
  mine:
    command: "list"
    as: player
    permission: mcdashboard.player
  confirmed:
    command: "list"
    confirm: true
    permission: mcdashboard.player
  locked:
    command: "list"
YML
run
wait_for 180 sh -c "docker logs mcd-smoke-pnx 2>&1 | grep -q 'Done'"
docker run -d --name mcd-smoke-bot --network $NET -e PYTHONDONTWRITEBYTECODE=1 -v "$W/endpilot:/ep" -w /ep python:3.12-slim sh -c \
  'apt-get update -qq && apt-get install -y -qq git >/dev/null 2>&1; python -m venv /v && . /v/bin/activate && pip install -q --only-binary=bedrock-protocol -e ".[nethernet,skin]" >/dev/null 2>&1; python smoke_bot.py http://mcd-smoke-pnx:19132' >/dev/null
wait_for 400 sh -c "docker logs mcd-smoke-bot 2>&1 | grep -q 'pairing code is'" || { echo "FAIL  no pairing code from the Bedrock player"; docker logs mcd-smoke-bot 2>&1 | tail -8; exit 1; }
echo "== powernukkitx (Bedrock player)"
CODE=$(docker logs mcd-smoke-bot 2>&1 | grep -o '[A-Z0-9]\{4\}-[A-Z0-9]\{4\}' | head -1 || true)
paired=$(api POST /v1/auth "{\"otp\":\"$CODE\",\"deviceLabel\":\"smoke\"}")
check "the device pairs" "$(status "$paired")" 200
TOKEN=$(body "$paired" | jget "d['accessToken']")
list=$(api GET /v1/actions)
check "the player sees the actions their permission allows" "$(body "$list" | jget "','.join(a['id'] for a in d['actions'])")" "players,mine,confirmed"
r=$(api POST /v1/actions/players '{}')
check "a console action runs" "$(status "$r")" 200
check "the console's feedback is captured" "$(body "$r" | jget "d['captured']")" True
check "and holds what the command printed" "$(body "$r" | jget "int(any('online' in l.lower() or 'players' in l.lower() for l in d['output']))")" 1
r=$(api POST /v1/actions/mine '{}')
check "an action as the player runs" "$(status "$r")" 200
sleep 3
n=$(docker logs mcd-smoke-bot 2>&1 | grep -c 'TEXT .*\(online\|players\)' || true)
check "the player got the answer" "$([ "$n" -gt 0 ] && echo yes || echo no)" yes
check "a confirm action without a token is refused" "$(status "$(api POST /v1/actions/confirmed '{}')")" 428
T=$(body "$(api POST /v1/actions/confirmed/prepare '{}')" | jget "d['token']")
check "the prepared token runs it" "$(status "$(api POST /v1/actions/confirmed "{\"token\":\"$T\"}")")" 200
check "an action the player may not run does not exist for them" "$(status "$(api POST /v1/actions/locked '{}')")" 404
if [ $fail -eq 0 ]; then echo "all ok"; else echo "FAILED"; fi
exit $fail
