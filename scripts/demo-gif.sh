#!/usr/bin/env bash
# Records the README's demo GIF, docs/demo/demo.gif: the management panel in four scenes (a checker approves a large
# transfer, a reversal is requested, a second checker approves it, the audit trail is verified), with synthetic data
# only. It runs a compose project of its own, corebank-demo, so the stack you work with and its data are never
# touched, and deletes that project when it ends: `docker compose -p corebank-demo down -v` removes only volumes named
# corebank-demo_*. Your own stack (corebank-lite) must be stopped first, because Docker's memory does not hold both;
# the script refuses to start while it runs.
#
# Steps: start the panel, the gateway, the services and the infrastructure; load scripts/demo-data.sh's accounts and
# transfers; run the scenes with Playwright (e2e-tests/browser/demo, its own config, never part of the end-to-end
# tests), one video each; join them with ffmpeg into a GIF and check its size.
#
# Tools, used in their images and never distributed with this repository:
#   - Playwright: the end-to-end tests' browser image (e2e-tests/browser/Dockerfile, Apache-2.0).
#   - ffmpeg 9.0.2: linuxserver/ffmpeg, pinned below by tag and digest; the image's own files are GPL-3.0. FFmpeg is
#     LGPL-2.1-or-later; this build enables GPL-3.0 parts (--enable-gpl --enable-version3) and the non-free AAC
#     encoder libfdk_aac (--enable-nonfree), so `ffmpeg -L` says it is not legally redistributable. It is only run
#     here: nothing of it is in this repository, and the GIF uses no audio and none of the non-free parts.
#   - The captions use Liberation Sans from the Playwright image (SIL Open Font License 1.1); the GIF holds rendered
#     text, not the font.
#
# The video shows the page only, never an address bar; the password is typed into Keycloak's field, which shows
# dots, and reaches the browser container as an environment variable, never as an argument or in a file.
#
# Needs docker and a complete .env. Settings (environment): DEMO_GIF (docs/demo/demo.gif).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
readonly ROOT
readonly PROJECT=corebank-demo
readonly WORKING_PROJECT=corebank-lite
readonly FFMPEG_DIGEST=sha256:81b3bce203e02a7f8b1e031de6f54ad8581293ac3d85fb27bc9edd97c17913db
readonly FFMPEG_IMAGE="linuxserver/ffmpeg:9.0.2-cli-ls93@$FFMPEG_DIGEST"
readonly BROWSER_IMAGE=corebank-demo/browser:local
readonly GIF="${DEMO_GIF:-$ROOT/docs/demo/demo.gif}"
readonly SCENES=4
readonly GIF_WIDTH=1024
readonly GIF_FRAMES_PER_SECOND=10
readonly GIF_COLOURS=128
# A README should open the GIF quickly: 5 MiB at most, about 40 seconds at most.
readonly MAX_GIF_BYTES=5242880
readonly MAX_GIF_SECONDS=40
readonly WAIT_SECONDS=600

fail() {
  echo "demo-gif.sh: $*" >&2
  exit 1
}

step() {
  echo "==> $*"
}

env_value() { # env_value <name>: the last value of <name> in .env
  local line
  line="$(grep "^$1=" "$ROOT/.env" | tail -n 1 || true)"
  printf '%s' "${line#*=}"
}

compose() {
  docker compose --project-directory "$ROOT" --project-name "$PROJECT" --file "$ROOT/docker-compose.yml" "$@"
}

remove_project() {
  step "removing the compose project $PROJECT and its volumes"
  compose --profile demo down --volumes --remove-orphans > /dev/null 2>&1 || true
  rm -rf "$recording"
}

join_scenes() { # join_scenes: the ffmpeg arguments that cut, scale and join the scenes and make one palette for all
  local inputs=() filters='' joined='' scene start
  for scene in $(seq 1 "$SCENES"); do
    start="$(cat "$recording/scenes/scene-$scene.start")"
    inputs+=(-ss "$start" -i "/recording/scenes/scene-$scene.webm")
    filters+="[$((scene - 1)):v]fps=$GIF_FRAMES_PER_SECOND,scale=$GIF_WIDTH:-1:flags=lanczos"
    filters+=",setpts=PTS-STARTPTS[v$scene];"
    joined+="[v$scene]"
  done
  filters+="${joined}concat=n=$SCENES:v=1:a=0,split[forPalette][forGif];"
  filters+="[forPalette]palettegen=max_colors=$GIF_COLOURS:stats_mode=diff[palette];"
  filters+="[forGif][palette]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle"
  printf '%s\0' "${inputs[@]}" -filter_complex "$filters" -loop 0 -y /output/demo.gif
}

[[ -f "$ROOT/.env" ]] || fail ".env is missing; scripts/create-env.sh makes one"
DEMO_USER_PASSWORD="$(env_value COREBANK_DEMO_USER_PASSWORD)"
[[ -n "$DEMO_USER_PASSWORD" ]] || fail "COREBANK_DEMO_USER_PASSWORD has no value in .env"
export DEMO_USER_PASSWORD
if [[ -n "$(docker compose --project-name "$WORKING_PROJECT" ps --quiet --status running 2> /dev/null)" ]]; then
  fail "your stack ($WORKING_PROJECT) is running; stop it first with: docker compose stop"
fi

recording="$(mktemp -d)"
# The browser runs as the Playwright image's unprivileged user and writes the scenes here.
chmod 0777 "$recording"
trap remove_project EXIT

step "starting $PROJECT (panel, gateway, services, infrastructure)"
BUILDX_NO_DEFAULT_ATTESTATIONS=1 compose up --detach --build --wait --wait-timeout "$WAIT_SECONDS" \
  panel audit-service > /dev/null
step "loading the demo data"
compose --profile demo run --rm demo-data > /dev/null

step "recording the scenes"
docker build --quiet --tag "$BROWSER_IMAGE" "$ROOT/e2e-tests/browser" > /dev/null
docker run --rm --network "${PROJECT}_edge" --env DEMO_USER_PASSWORD --volume "$recording:/recording" \
  "$BROWSER_IMAGE" npx playwright test --config demo.config.ts

step "joining the scenes into $GIF"
mkdir -p "$(dirname "$GIF")"
output="$(mktemp -d)"
chmod 0777 "$output"
join_scenes | xargs -0 docker run --rm --volume "$recording:/recording:ro" --volume "$output:/output" \
  "$FFMPEG_IMAGE" -hide_banner -loglevel error
mv "$output/demo.gif" "$GIF"
rmdir "$output"

size="$(wc -c < "$GIF" | tr -d ' ')"
seconds="$(docker run --rm --entrypoint ffprobe --volume "$(dirname "$GIF"):/gif:ro" "$FFMPEG_IMAGE" \
  -v error -show_entries format=duration -of csv=p=0 "/gif/$(basename "$GIF")")"
echo "demo-gif.sh: $GIF, $size bytes, ${seconds%.*} seconds"
((size <= MAX_GIF_BYTES)) || fail "the GIF is larger than $MAX_GIF_BYTES bytes"
((${seconds%.*} <= MAX_GIF_SECONDS)) || fail "the GIF is longer than $MAX_GIF_SECONDS seconds"
