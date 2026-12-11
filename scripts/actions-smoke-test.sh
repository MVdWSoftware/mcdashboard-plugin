#!/usr/bin/env bash
# Smoke test of the actions (docs/actions.md) on a real Paper server in Docker: a bot player joins, pairs a device through
# `/mcdashboard link`, and the script runs actions over the REST API the way the app does, then checks what the server did:
# the command ran as console or as the player, its feedback was captured, a value that tries to become a second command was
# refused, an action needs its permission (also for an operator), asks for its confirmation token and cools down.
# Needs docker, curl, python3 and a built tree (mvn -B package). Uses throwaway containers named mcd-smoke-* and the docker
# network mcd-smoke-net (no published ports: the API is read through a curl container on the same network), and removes
# them at the end. The bot is mineflayer in a node container (npm install needs network access).
# Usage: scripts/actions-smoke-test.sh [workdir]
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
W=${1:-$(mktemp -d)}
NET=mcd-smoke-net
MC=1.21.4
fail=0
cleanup() { for c in mcd-smoke-paper mcd-smoke-bot; do docker logs $c > "$W/logs-$c.txt" 2>&1 || true; docker rm -f $c >/dev/null 2>&1 || true; done; docker network rm $NET >/dev/null 2>&1 || true; }
trap cleanup EXIT
for c in mcd-smoke-paper mcd-smoke-bot; do docker rm -f $c >/dev/null 2>&1 || true; done
check() { if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected '$3', got '$2'"; fail=1; fi; }
contains() { if printf '%s' "$2" | grep -q -- "$3"; then echo "ok    $1"; else echo "FAIL  $1: '$3' not in '$2'"; fail=1; fi; }
wait_for() { # wait_for <seconds> <test command...>
  local end=$((SECONDS+$1)); shift
  until "$@" 2>/dev/null; do
    [ $SECONDS -lt $end ] || return 1
    sleep 3
  done
}
# The server runs as its own uid, so files it wrote are edited by a one-shot container that mounts the same folder.
edit() { # edit <file under $W> <sed expression>...
  docker run -i --rm --network none -v "$W:/w" -w /w --entrypoint sh itzg/minecraft-server -s -- "$@" <<'SH'
f=$1; shift
[ -f "$f" ] || { echo "no such file: $f" >&2; exit 1; }
for e in "$@"; do sed -i "$e" "$f"; done
SH
}
put() { # put <file under $W>: write stdin to a file in the server folder
  docker run -i --rm --network none -v "$W:/w" -w /w --entrypoint sh itzg/minecraft-server -c 'cat > "$1"' -- "$1"
}
rcon() { docker exec mcd-smoke-paper rcon-cli "$@" 2>&1 | sed 's/\x1b\[[0-9;]*m//g'; }
# api <method> <path> [json body]: status and body of one request, with the paired device's token when there is one.
api() {
  local args=(-s -w '\n%{http_code}' -A 'MCDashboard/1.0.0 (android)' -X "$1")
  [ -n "${TOKEN:-}" ] && args+=(-H "Authorization: Bearer $TOKEN")
  [ -n "${3:-}" ] && args+=(-H 'Content-Type: application/json' -d "$3")
  docker run --rm --network $NET curlimages/curl "${args[@]}" "http://mcd-smoke-paper:1553$2"
}
status() { printf '%s' "$1" | tail -n1; }
body() { printf '%s' "$1" | sed '$d'; }
jget() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }
server_log() { docker logs mcd-smoke-paper 2>&1; }

mkdir -p "$W"/paper/plugins/PlaceholderAPI/expansions "$W"/bot
cd "$W"
docker network create $NET >/dev/null 2>&1 || true
cp "$ROOT/spigot/target/MCDashboard.jar" paper/plugins/
curl -sfL -o paper/plugins/PlaceholderAPI.jar https://github.com/PlaceholderAPI/PlaceholderAPI/releases/download/2.12.3/PlaceholderAPI-2.12.3.jar
cat > bot/bot.js <<JS
const mineflayer = require('mineflayer');
const bot = mineflayer.createBot({ host: 'mcd-smoke-paper', port: 25565, username: 'Tester', version: '$MC', auth: 'offline' });
bot.once('spawn', () => console.log('SPAWNED'));
bot.on('error', (e) => console.log('ERROR ' + e.message));
bot.on('kicked', (r) => console.log('KICKED ' + r));
setInterval(() => {}, 1 << 30);
JS
paper() { docker run -d --name mcd-smoke-paper --network $NET -e EULA=TRUE -e TYPE=PAPER -e VERSION=$MC -e ONLINE_MODE=false \
  -e ENABLE_RCON=true -e RCON_PASSWORD=smoke -e MEMORY=1G -e SPAWN_PROTECTION=0 -v "$W/paper:/data" itzg/minecraft-server >/dev/null; }

# Pass 1: let the plugin write its default files, then configure them.
paper
wait_for 240 test -f paper/plugins/MCDashboard/config.yml
docker stop mcd-smoke-paper >/dev/null
docker rm mcd-smoke-paper >/dev/null
edit paper/plugins/MCDashboard/config.yml '0,/enabled: false/s//enabled: true/' 's/mode: self-signed/mode: off/' \
  '/^actions:/,/^[a-z]/ s/enabled: false/enabled: true/'
put paper/plugins/MCDashboard/actions.yml <<'YML'
actions:
  say-hello:
    command: "say hello from {who}"
    args:
      who: { type: player }
  online:
    command: "list"
    output: capture
    permission: mcdashboard.action.say-hello
  cool:
    command: "say cooling"
    cooldown: 60s
    permission: mcdashboard.action.say-hello
  reboot:
    command: "say confirmed {minutes}"
    confirm: true
    args:
      minutes: { type: int, min: 1, max: 30, default: 5 }
    permission: mcdashboard.action.say-hello
  wave:
    command: "me waves"
    as: player
    permission: mcdashboard.action.say-hello
  locked:
    command: "say this must never run"
YML
# The node mcdashboard.action.say-hello is granted to everybody; 'locked' (mcdashboard.action.locked) is not, not even to operators.
put paper/permissions.yml <<'YML'
mcdashboard.action.say-hello:
  default: true
YML

# Pass 2: run, let the bot join and pair its device.
paper
wait_for 240 sh -c "docker logs mcd-smoke-paper 2>&1 | grep -q 'Done ('"
docker run -d --name mcd-smoke-bot --network $NET -v "$W/bot:/bot" -w /bot node:22 sh -c 'npm i mineflayer --silent --no-audit --no-fund && node bot.js' >/dev/null
wait_for 300 sh -c "docker logs mcd-smoke-bot 2>&1 | grep -q 'SPAWNED'" || { echo "FAIL  the bot could not join"; docker logs mcd-smoke-bot 2>&1 | tail -5; exit 1; }
rcon op Tester >/dev/null
echo "== paper $MC with actions"
CODE=$(rcon mcdashboard link Tester | grep -o "[A-Z0-9]\{4\}-[A-Z0-9]\{4\}" | head -1 || true)
[ -n "$CODE" ] || { echo "FAIL  no pairing code"; exit 1; }
paired=$(api POST /v1/auth "{\"otp\":\"$CODE\",\"deviceLabel\":\"smoke\"}")
check "the device pairs" "$(status "$paired")" 200
TOKEN=$(body "$paired" | jget "d['accessToken']")

contains "info advertises actions" "$(body "$(api GET /v1/info)")" '"actions"'
list=$(api GET /v1/actions)
check "the list answers" "$(status "$list")" 200
check "the player sees their actions, an operator included and 'locked' left out" "$(body "$list" | jget "','.join(a['id'] for a in d['actions'])")" "say-hello,online,cool,reboot,wave"
contains "the command is never sent to the app" "$(body "$list")" '"kind":"button"'
if body "$list" | grep -q 'say hello from'; then echo "FAIL  the list leaks a command"; fail=1; else echo "ok    the list leaks no command"; fi

r=$(api POST /v1/actions/say-hello '{"args":{"who":"Steve"},"requestId":"smoke-request-1"}')
check "an action runs" "$(status "$r")" 200
sleep 2
contains "the console ran the command" "$(server_log)" '\[Server\] hello from Steve'
r=$(api POST /v1/actions/say-hello '{"args":{"who":"Steve;stop"}}')
check "a value with a second command is refused" "$(status "$r")" 422
r=$(api POST /v1/actions/say-hello '{"args":{"who":"Steve\nstop"}}')
check "a value with a newline is refused" "$(status "$r")" 422
sleep 2
check "the server is still up" "$(docker inspect -f '{{.State.Running}}' mcd-smoke-paper)" true
check "the injected command did not run" "$(server_log | grep -c 'Stopping the server')" 0

r=$(api POST /v1/actions/online '{}')
check "an action with output: capture runs" "$(status "$r")" 200
check "its output was captured on Paper" "$(body "$r" | jget "d['captured']")" True
contains "and holds what the command printed" "$(body "$r")" 'players online'

r=$(api POST /v1/actions/reboot '{}')
check "a confirm action without a token is refused" "$(status "$r")" 428
p=$(api POST /v1/actions/reboot/prepare '{"args":{"minutes":9}}')
check "preparing gives a token" "$(status "$p")" 200
T=$(body "$p" | jget "d['token']")
r=$(api POST /v1/actions/reboot "{\"args\":{\"minutes\":10},\"token\":\"$T\"}")
check "a token for other values is refused" "$(status "$r")" 403
p=$(api POST /v1/actions/reboot/prepare '{"args":{"minutes":9}}')
T=$(body "$p" | jget "d['token']")
r=$(api POST /v1/actions/reboot "{\"args\":{\"minutes\":9},\"token\":\"$T\"}")
check "the right token runs it" "$(status "$r")" 200
r=$(api POST /v1/actions/reboot "{\"args\":{\"minutes\":9},\"token\":\"$T\"}")
check "and is used up" "$(status "$r")" 403
sleep 2
contains "the confirmed command ran" "$(server_log)" 'confirmed 9'

r=$(api POST /v1/actions/cool '{}')
check "a cooldown action runs" "$(status "$r")" 200
r=$(api POST /v1/actions/cool '{}')
check "and then cools down" "$(status "$r")" 429

r=$(api POST /v1/actions/wave '{}')
check "an action as the player runs" "$(status "$r")" 200
sleep 2
contains "as the player" "$(server_log)" 'Tester waves'

r=$(api POST /v1/actions/locked '{}')
check "an operator may not run an action nobody granted" "$(status "$r")" 404
check "and it did not run" "$(server_log | grep -c 'this must never run')" 0
contains "the audit log records the run" "$(docker exec mcd-smoke-paper cat plugins/MCDashboard/audit.log)" '"action":"say-hello"'

if [ $fail -eq 0 ]; then echo "all ok"; else echo "FAILED"; fi
exit $fail
