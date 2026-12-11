#!/usr/bin/env bash
# Smoke test of the actions on a real Velocity and a real BungeeCord in Docker, with a Paper lobby behind them: a bot player
# joins each proxy, pairs a device with `/mcdashboard link` typed in chat, and the script runs actions over the REST API the way
# the app does. An action runs a proxy command (`glist`) as the console or as the player; the script checks that the proxy ran it
# (its log, or the answer the player received). An action with `output: capture` returns what the console was told.
# Needs docker, curl, python3 and a built tree (mvn -B package). The bot is mineflayer in a node container.
# Usage: scripts/actions-proxy-smoke-test.sh [workdir]
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
W=${1:-$(mktemp -d)}
NET=mcd-smoke-net
MC=1.21.4
fail=0
CONTAINERS="mcd-smoke-paper mcd-smoke-vel mcd-smoke-bun mcd-smoke-bot-vel mcd-smoke-bot-bun"
cleanup() { for c in $CONTAINERS; do docker logs $c > "$W/logs-$c.txt" 2>&1 || true; docker rm -f $c >/dev/null 2>&1 || true; done; docker network rm $NET >/dev/null 2>&1 || true; }
trap cleanup EXIT
for c in $CONTAINERS; do docker rm -f $c >/dev/null 2>&1 || true; done
check() { if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: expected '$3', got '$2'"; fail=1; fi; }
wait_for() { local end=$((SECONDS+$1)); shift; until "$@" 2>/dev/null; do [ $SECONDS -lt $end ] || return 1; sleep 3; done; }
edit() { # edit <file under $W> <sed expression>...: as the user that owns the file the server wrote
  docker run -i --rm --network none -v "$W:/w" -w /w --entrypoint sh itzg/minecraft-server -s -- "$@" <<'SH'
f=$1; shift
[ -f "$f" ] || { echo "no such file: $f" >&2; exit 1; }
for e in "$@"; do sed -i "$e" "$f"; done
SH
}
put() { docker run -i --rm --network none -v "$W:/w" -w /w --entrypoint sh itzg/minecraft-server -c 'cat > "$1"' -- "$1"; }
# api <host> <method> <path> [json]
api() {
  local args=(-s -w '\n%{http_code}' -A 'MCDashboard/1.0.0 (android)' -X "$2")
  [ -n "${TOKEN:-}" ] && args+=(-H "Authorization: Bearer $TOKEN")
  [ -n "${4:-}" ] && args+=(-H 'Content-Type: application/json' -d "$4")
  docker run --rm --network $NET curlimages/curl "${args[@]}" "http://$1:1553$3"
}
status() { printf '%s' "$1" | tail -n1; }
body() { printf '%s' "$1" | sed '$d'; }
jget() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval(sys.argv[1]))" "$1"; }

mkdir -p "$W"/{paper/plugins/PlaceholderAPI/expansions,vel/plugins,bun/plugins,bot}
cd "$W"
docker network create $NET >/dev/null 2>&1 || true
cp "$ROOT/spigot/target/MCDashboard.jar" paper/plugins/
cp "$ROOT/velocity/target/MCDashboard-Velocity.jar" vel/plugins/
cp "$ROOT/bungee/target/MCDashboard-Bungee.jar" bun/plugins/
curl -sfL -o paper/plugins/PlaceholderAPI.jar https://github.com/PlaceholderAPI/PlaceholderAPI/releases/download/2.12.3/PlaceholderAPI-2.12.3.jar
cat > bot/bot.js <<JS
const mineflayer = require('mineflayer');
const [host, name] = process.argv.slice(2);
const bot = mineflayer.createBot({ host, port: 25577, username: name, version: '$MC', auth: 'offline' });
bot.once('spawn', () => { console.log('SPAWNED'); setTimeout(() => bot.chat('/mcdashboard link'), 3000); });
bot.on('message', (m) => console.log('MSG ' + m.toString()));
bot.on('error', (e) => console.log('ERROR ' + e.message));
bot.on('kicked', (r) => console.log('KICKED ' + r));
setInterval(() => {}, 1 << 30);
JS

# Pass 1: let every server write its default files, then configure them.
docker run -d --name mcd-smoke-paper --network $NET -e EULA=TRUE -e TYPE=PAPER -e VERSION=$MC -e ONLINE_MODE=false -e MEMORY=1G -v "$W/paper:/data" itzg/minecraft-server >/dev/null
docker run -d --name mcd-smoke-vel --network $NET -e TYPE=VELOCITY -e MEMORY=512M -v "$W/vel:/server" itzg/mc-proxy >/dev/null
docker run -d --name mcd-smoke-bun --network $NET -e TYPE=BUNGEECORD -e MEMORY=512M -v "$W/bun:/server" itzg/mc-proxy >/dev/null
wait_for 300 sh -c 'for f in vel/plugins/mcdashboard/config.yml bun/plugins/MCDashboard/config.yml vel/velocity.toml bun/config.yml; do [ -f "$f" ] || exit 1; done'
sleep 5
docker stop mcd-smoke-vel mcd-smoke-bun >/dev/null
ACTIONS='actions:
  players:
    command: "glist"
    output: capture
    permission: mcdashboard.player
  mine:
    command: "MINE"
    as: player
    permission: mcdashboard.player
  confirmed:
    command: "glist"
    confirm: true
    permission: mcdashboard.player
  locked:
    command: "glist"'
# What a player may run on each proxy: Velocity lets a player use /server, BungeeCord /glist (the console runs /glist on both).
for pair in "vel/plugins/mcdashboard server" "bun/plugins/MCDashboard glist"; do
  set -- $pair; d=$1; mine=$2
  edit "$d/config.yml" '0,/enabled: false/s//enabled: true/' 's/mode: self-signed/mode: off/' '/^actions:/,/^[a-z]/ s/enabled: false/enabled: true/'
  printf '%s\n' "$ACTIONS" | sed "s/MINE/$mine/" | put "$d/actions.yml"
done
edit vel/velocity.toml 's/^online-mode = true/online-mode = false/' 's#lobby = "127.0.0.1:30066"#lobby = "mcd-smoke-paper:25565"#' 's#try = \["lobby"\]#try = ["lobby"]#'
edit bun/config.yml 's/^online_mode: true/online_mode: false/' 's/address: localhost:25565/address: mcd-smoke-paper:25565/'
docker start mcd-smoke-vel mcd-smoke-bun >/dev/null
wait_for 240 sh -c "docker logs mcd-smoke-paper 2>&1 | grep -q 'Done ('"
sleep 40

# One bot per proxy. The package is installed once, before they start: two containers installing into the same folder race.
docker run --rm -v "$W/bot:/bot" -w /bot node:22 npm i mineflayer --silent --no-audit --no-fund
for p in "velocity vel Steve" "bungee bun Alex"; do
  set -- $p
  name=$1; c=$2; player=$3
  docker run -d --name mcd-smoke-bot-$c --network $NET -v "$W/bot:/bot" -w /bot node:22 node bot.js mcd-smoke-$c $player >/dev/null
done
wait_for 300 sh -c "docker logs mcd-smoke-bot-vel 2>&1 | grep -q SPAWNED && docker logs mcd-smoke-bot-bun 2>&1 | grep -q SPAWNED" || { echo "FAIL  a bot could not join"; docker logs mcd-smoke-bot-vel 2>&1 | tail -3; docker logs mcd-smoke-bot-bun 2>&1 | tail -3; exit 1; }
sleep 8

for p in "velocity vel" "bungee bun"; do
  set -- $p
  name=$1; c=$2; host=mcd-smoke-$c
  echo "== $name"
  CODE=$(docker logs mcd-smoke-bot-$c 2>&1 | grep -o '[A-Z0-9]\{4\}-[A-Z0-9]\{4\}' | head -1 || true)
  [ -n "$CODE" ] || { echo "FAIL  $name: no pairing code in chat"; docker logs mcd-smoke-bot-$c 2>&1 | tail -8; fail=1; continue; }
  TOKEN=""
  paired=$(api $host POST /v1/auth "{\"otp\":\"$CODE\",\"deviceLabel\":\"smoke\"}")
  check "$name: the device pairs" "$(status "$paired")" 200
  TOKEN=$(body "$paired" | jget "d['accessToken']")
  list=$(api $host GET /v1/actions)
  check "$name: the player sees the actions their permission allows" "$(body "$list" | jget "','.join(a['id'] for a in d['actions'])")" "players,mine,confirmed"
  r=$(api $host POST /v1/actions/players '{}')
  check "$name: a console action runs" "$(status "$r")" 200
  check "$name: the console's feedback is captured" "$(body "$r" | jget "d['captured']")" True
  check "$name: and holds what the command printed" "$(body "$r" | jget "int(any('online' in l.lower() or 'connected' in l.lower() for l in d['output']))")" 1
  r=$(api $host POST /v1/actions/mine '{}')
  check "$name: an action as the player runs" "$(status "$r")" 200
  sleep 3
  n=$(docker logs mcd-smoke-bot-$c 2>&1 | grep -c 'MSG .*\([Oo]nline\|lobby\)' || true)
  check "$name: the player got the answer" "$([ "$n" -gt 0 ] && echo yes || echo no)" yes
  r=$(api $host POST /v1/actions/confirmed '{}')
  check "$name: a confirm action without a token is refused" "$(status "$r")" 428
  T=$(body "$(api $host POST /v1/actions/confirmed/prepare '{}')" | jget "d['token']")
  r=$(api $host POST /v1/actions/confirmed "{\"token\":\"$T\"}")
  check "$name: the prepared token runs it" "$(status "$r")" 200
  r=$(api $host POST /v1/actions/locked '{}')
  check "$name: an action the player may not run does not exist for them" "$(status "$r")" 404
done
if [ $fail -eq 0 ]; then echo "all ok"; else echo "FAILED"; fi
exit $fail
