#!/usr/bin/env bash
# Builds inside Docker; nothing but Docker is needed on the host.
# Usage: ./build.sh [gradle tasks...]   (default: assembleDebug)
#        ./build.sh --stop              removes the warm build container
#
# Locally the container is kept running so the Gradle daemon stays warm between builds.
# In CI (CI=true) a throwaway container is used instead.
set -euo pipefail
cd "$(dirname "$0")"

IMAGE="habitlock-android-builder"
NAME="habitlock-builder"

if [[ "${1:-}" == "--stop" ]]; then
  docker rm -f "$NAME" >/dev/null 2>&1 || true
  exit 0
fi

TASKS=("${@:-assembleDebug}")
# Tagged by the Dockerfile's contents, so the image is only rebuilt when that changes.
IMAGE="$IMAGE:$(sha256sum docker/Dockerfile | cut -c1-12)"
docker image inspect "$IMAGE" >/dev/null 2>&1 || docker build -t "$IMAGE" -f docker/Dockerfile docker

MOUNTS=(
  -v "$PWD":/project
  -v habitlock-gradle-cache:/root/.gradle
  -v habitlock-android-home:/root/.android
  -v "${HABITLOCK_M2:-habitlock-m2-cache}":/root/.m2
  -w /project
)
# Passed by name only, so the value never shows up in the process list.
SIGNING=(-e HABITLOCK_KEYSTORE_PASSWORD)
OWN="chown -R $(id -u):$(id -g) /project/app/build /project/app/schemas /project/core/build /project/.gradle /project/build /project/.kotlin 2>/dev/null"

if [[ "${CI:-}" == "true" ]]; then
  docker run --rm "${SIGNING[@]}" "${MOUNTS[@]}" "$IMAGE" bash -c 'gradle "$@" --no-daemon --console=plain; s=$?; '"$OWN"'; exit $s' _ "${TASKS[@]}"
else
  # Start again if the image changed since the container was created.
  if [[ "$(docker inspect -f '{{.Image}} {{.State.Running}}' "$NAME" 2>/dev/null)" != "$(docker image inspect -f '{{.Id}}' "$IMAGE") true" ]]; then
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    docker run -d --name "$NAME" "${MOUNTS[@]}" "$IMAGE" sleep infinity >/dev/null
  fi
  docker exec "${SIGNING[@]}" "$NAME" bash -c 'gradle "$@" --console=plain; s=$?; '"$OWN"'; exit $s' _ "${TASKS[@]}"
fi
