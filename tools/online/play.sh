#!/usr/bin/env bash
# Two real games on a real server, all on this machine: fabric/src/online tells them what to do. Made for GitHub's Linux machines.
#   tools/online/play.sh <folder for logs and pictures>
# DELAY=40 puts so many milliseconds on every way between them (needs root).
# SHADERS=1 gives One what many play with, Iris, Sodium and a shader pack, on Vulkan, and only looks whether that goes together.
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
to=$1
mkdir -p "$to"
cd "$root/fabric"
run=run/online
rm -rf "$run"
mkdir -p "$run/server"
echo "eula=true" > "$run/server/eula.txt"
cat > "$run/server/server.properties" <<EOF
online-mode=false
white-list=false
enforce-whitelist=false
server-port=25599
server-ip=127.0.0.1
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
allow-flight=true
view-distance=6
simulation-distance=6
max-players=8
difficulty=normal
EOF
for who in One Two; do
    mkdir -p "$run/$who/mods"
    cat > "$run/$who/options.txt" <<EOF
preferredGraphicsBackend:"opengl"
pauseOnLostFocus:false
inactivityFpsLimit:"minimized"
onboardAccessibility:false
skipMultiplayerWarning:true
tutorialStep:none
enableVsync:false
maxFps:60
renderDistance:4
simulationDistance:5
guiScale:2
soundCategory_master:0.0
EOF
done
# Two guns with numbers of our own, so that there is something to fire without Halo's files.
for who in server One Two; do
    mkdir -p "$run/$who/halo3mc/assets"
    cp "$root/tools/couch/arms.json" "$run/$who/halo3mc/assets/"
done

if [ -n "${SHADERS:-}" ]; then
    touch "$run/server/shaders"
    mkdir -p "$run/One/shaderpacks" "$run/One/config"
    fetch() { # project, folder, loader
        python3 - "$1" "$3" "$2" <<'PY'
import json, pathlib, sys, urllib.parse, urllib.request
project, loader, folder = sys.argv[1:]
ask = lambda url: urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "halo3mc tests"}))
query = {"loaders": json.dumps([loader])} | ({"game_versions": json.dumps(["26.4.1"])} if loader == "fabric" else {})
found = json.load(ask(f"https://api.modrinth.com/v2/project/{project}/version?" + urllib.parse.urlencode(query)))
file = next(f for f in found[0]["files"] if f["primary"])
pathlib.Path(folder, file["filename"]).write_bytes(ask(file["url"]).read())
print(file["filename"])
PY
    }
    fetch iris "$run/One/mods" fabric
    fetch sodium "$run/One/mods" fabric
    pack=$(fetch complementary-unbound "$run/One/shaderpacks" iris)
    printf 'enableShaders=true\nshaderPack=%s\nmaxShadowRenderDistance=8\n' "$pack" > "$run/One/config/iris.properties"
    sed -i 's/"opengl"/"vulkan"/; s/^renderDistance.*/renderDistance:2/' "$run/One/options.txt"
    ls "$run/One/mods" "$run/One/shaderpacks"
fi

./gradlew --no-daemon classes onlineClasses > "$to/build.txt" 2>&1 || { cat "$to/build.txt"; exit 1; }
if [ -n "${DELAY:-}" ]; then
    sudo tc qdisc add dev lo root netem delay "${DELAY}ms" && echo "every way takes $DELAY ms"
fi
./gradlew --no-daemon runOnlineServer > "$to/server.txt" 2>&1 &
server=$!
for i in $(seq 1 90); do grep -q "Done (" "$to/server.txt" && break; sleep 2; done
grep "Done (" "$to/server.txt" || { tail -60 "$to/server.txt"; kill $server; exit 1; }
timeout 25m ./gradlew --no-daemon runOnlineOne > "$to/one.txt" 2>&1 &
one=$!
sleep 45 # Two comes late
timeout 25m ./gradlew --no-daemon runOnlineTwo > "$to/two.txt" 2>&1 &
two=$!
while kill -0 $server 2> /dev/null; do
    if ! kill -0 $one 2> /dev/null || ! kill -0 $two 2> /dev/null; then
        sleep 25 # it may just be over
        kill -0 $server 2> /dev/null && echo "one of the games is gone" && pkill -f 'online/server|onlineServer' ; kill $server 2> /dev/null
        break
    fi
    sleep 3
done
echo "the server has ended"
sleep 5
kill $one $two 2> /dev/null
[ -n "${DELAY:-}" ] && sudo tc qdisc del dev lo root
mkdir -p "$to/run/halo/couchcraft-dev"
for who in One Two; do cp "$run/$who/"*.png "$to/run/halo/couchcraft-dev/" 2> /dev/null; done
grep -h "\[online\]" "$to/server.txt" "$to/one.txt" "$to/two.txt" | sed 's/.*\[online\]/[online]/'
grep -q "Script complete: [0-9]* checks passed, 0 failed" "$to/server.txt" && ! grep -h "\[online\] CHECK FAIL" "$to/one.txt" "$to/two.txt"
