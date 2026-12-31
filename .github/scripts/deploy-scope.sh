#!/bin/bash
# deploy-scope.sh: which copies of the server a change concerns, from its files (one per line on stdin).
# Prints "platform=true|false" and "game=true|false" (GITHUB_OUTPUT). The same image runs both; this only avoids
# restarting the one that did not change. When in doubt, both.
#   only the game      the engine, its cards, and the rooms with what goes on inside them
#   only the platform  the controllers of the site
#   neither            tests, documentation
# A push with only cards does not get here: ci-cd.yml publishes them instead of deploying (cards_only).
set -euo pipefail
platform=false game=false
J=drive_manager/src/main/java/com/drive/drive_manager
while IFS= read -r file; do
  case "$file" in
    '') ;;
    *.md | */src/test/* | */src/commonTest/* | */src/jvmTest/* | */src/jsTest/* | eras-engine/js-smoke/* | .github/* | card-data/* | docker-compose.yml) ;;
    # The names' key (service/CardNames) is the platform's use of the engine
    eras-engine/*/engine/CardKeys.kt) platform=true game=true ;;
    eras-engine/*) game=true ;;
    $J/simulator/room/* | $J/simulator/bot/* | $J/simulator/offline/* | $J/simulator/engine/* | $J/simulator/mission/*) game=true ;;
    $J/controller/SystemController.java) platform=true game=true ;;
    $J/controller/*) platform=true ;;
    *) platform=true game=true ;;
  esac
done
echo "platform=$platform"
echo "game=$game"
