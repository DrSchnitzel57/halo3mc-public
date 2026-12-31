#!/usr/bin/env bash
# Plays HaloSuite: two Spartans in one window, in the real game, with Couchcraft and our mod. Made for GitHub's Linux machines, which have
# no screen and no graphics card, and for its Macs. Couchcraft is fetched, never kept here.
#   tools/couch/play.sh <halo3mc.jar> <empty folder>
set -euo pipefail
COUCHCRAFT=https://github.com/JCruzGhy/Couchcraft
VERSION=1ee1b87c1c9f3c7f74e4dbdf4ad6259a79ab26f0
here=$(cd "$(dirname "$0")" && pwd)
jar=$(realpath "$1")
place=$2

git init -q "$place"
cd "$place"
git fetch -q --depth 1 "$COUCHCRAFT" "$VERSION"
git checkout -q FETCH_HEAD

# Our script becomes one more of theirs, and may see our mod.
cp "$here/HaloSuite.java" src/dev/java/dev/couchcraft/dev/
perl -pi -e 's|case "session" -> new SessionSuite\(\);|$&\n\t\t\tcase "halo" -> new HaloSuite();|' src/dev/java/dev/couchcraft/dev/Suite.java
grep -q HaloSuite src/dev/java/dev/couchcraft/dev/Suite.java
printf '\ndependencies {\n\tdevCompileOnly files("%s")\n\tdevCompileOnly fabricApi.module("fabric-lifecycle-events-v1", project.fabric_api_version)\n}\n' "$jar" >> build.gradle
echo 'fabric-api:0.170.1+26.4.1' > config/mods/halo.txt

game=run/halo
mkdir -p "$game/mods"
cp "$jar" "$game/mods/"
# Two guns with numbers of our own, so that there is something to fire without Halo's files.
mkdir -p "$game/halo3mc/assets"
cp "$here/arms.json" "$game/halo3mc/assets/"
cat > "$game/options.txt" <<EOF
preferredGraphicsBackend:"${BACKEND:-opengl}"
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

code=0
limit=$(command -v timeout || command -v gtimeout || true) # a Mac has none of its own
${limit:+"$limit" "${MINUTES:-14}m"} ./gradlew --no-daemon runClient -PwithMods=halo -PcouchDev=halo -PcouchSuite=halo -PcouchFolder=halo -PcouchSize=1280x720 > play.txt 2>&1 || code=$?
echo "The game ended with $code"
exit $code
