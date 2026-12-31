#!/usr/bin/env bash
# Records the README's demo in docs/demo: demo.gif, one monitored case in five scenes (an analyst opens a sanctions alert,
# works it as a case and proposes its closure, a supervisor approves, the evidence pack, an auditor asks who looked at
# the case), and the pictures of the closed case, the control report and the Grafana dashboard. Synthetic data only: the
# stack gets no GitHub token, so no change of a real repository is on them. It runs a compose project of its own,
# corebank-demo, so the stack you work with and its data are never touched, and deletes that project when it ends:
# `docker compose -p corebank-demo down -v` removes only volumes named corebank-demo_*. Your own stack (corebank-lite)
# must be stopped first, because Docker's memory does not hold both; the script refuses to start while it runs.
#
# With DEMO_REPOSITORY_PICTURE=true it also takes change-management.png and change-management-run.png: ITGC-CM-01 over
# this repository's own changes, which are public. Only then itgc-controls gets .env's GITHUB_ITGC_TOKEN, once
# everything else has been recorded.
#
# Steps: start the panel, the gateway, the services and the infrastructure; load the accounts and transfers of
# scripts/demo-data.sh and scripts/demo-alerts.sh and the accounts that break the access rules on purpose
# (scripts/itgc-violations.sh); run the scenes with Playwright (e2e-tests/browser/demo, its own config, never part of the
# end-to-end tests), one video each; let every control run again and take the pictures; join the scenes with ffmpeg into
# a GIF and check its size.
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
# Needs docker and a complete .env. Settings (environment): DEMO_DIRECTORY (docs/demo), DEMO_REPOSITORY_PICTURE (false).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
readonly ROOT
readonly PROJECT=corebank-demo
readonly WORKING_PROJECT=corebank-lite
readonly FFMPEG_DIGEST=sha256:81b3bce203e02a7f8b1e031de6f54ad8581293ac3d85fb27bc9edd97c17913db
readonly FFMPEG_IMAGE="linuxserver/ffmpeg:9.0.2-cli-ls93@$FFMPEG_DIGEST"
readonly BROWSER_IMAGE=corebank-demo/browser:local
readonly DIRECTORY="${DEMO_DIRECTORY:-$ROOT/docs/demo}"
readonly GIF="$DIRECTORY/demo.gif"
readonly PICTURES=(case controls dashboard)
readonly REPOSITORY_PICTURES=(change-management change-management-run)
readonly SCENES=5
readonly CONTROLS=9
readonly GIF_WIDTH=1024
readonly GIF_FRAMES_PER_SECOND=10
readonly GIF_COLOURS=64
# A README should open the GIF quickly: 5 MiB at most, about 50 seconds at most.
readonly MAX_GIF_BYTES=5242880
readonly MAX_GIF_SECONDS=50
readonly WAIT_SECONDS=600
readonly CONTROLS_WAIT_SECONDS=300
# With a token ITGC-CM-01 asks GitHub about every pull request, one after the other.
readonly REPOSITORY_WAIT_SECONDS=1200
readonly POLL_SECONDS=3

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

keep_pictures() { # keep_pictures <names...>
  local picture
  mkdir -p "$DIRECTORY"
  for picture in "$@"; do
    cp "$recording/pictures/$picture.png" "$DIRECTORY/$picture.png"
  done
}

browser() { # browser <Playwright's arguments>: the demo's browser in the project's network, on its own panel address
  docker run --rm --network "${PROJECT}_edge" --env DEMO_USER_PASSWORD --env AML_USER_PASSWORD \
    --env ITGC_USER_PASSWORD --env GRAFANA_ADMIN_PASSWORD --volume "$recording:/recording" \
    "$BROWSER_IMAGE" npx playwright test --config demo.config.ts "$@"
}

controls_run_since() { # controls_run_since <time>: how many controls have finished a run that started after it
  compose exec -T -e SINCE="$1" -e DATABASE="$(env_value ITGC_DB_NAME)" postgres sh -c \
    'psql -X -At -U "$POSTGRES_USER" -d "$DATABASE" -v since="$SINCE"' \
    <<< "SELECT count(DISTINCT control_id) FROM itgc_control_run WHERE started_at > :'since'"
}

# Every control runs a minute after itgc-controls starts, and then only every six hours (ADR-0033).
run_controls_again() { # run_controls_again <seconds to wait>
  local started since=$SECONDS deadline=$((SECONDS + $1))
  started="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  compose up --detach --no-deps --force-recreate --wait itgc-controls > /dev/null 2>&1
  until (($(controls_run_since "$started") == CONTROLS)); do
    ((SECONDS < deadline)) || fail "only $(controls_run_since "$started") of $CONTROLS controls ran within $1 s"
    sleep "$POLL_SECONDS"
  done
  echo "every control ran again after $((SECONDS - since)) s"
}

[[ -f "$ROOT/.env" ]] || fail ".env is missing; scripts/create-env.sh makes one"
DEMO_USER_PASSWORD="$(env_value COREBANK_DEMO_USER_PASSWORD)"
AML_USER_PASSWORD="$(env_value COREBANK_AML_USER_PASSWORD)"
ITGC_USER_PASSWORD="$(env_value COREBANK_ITGC_USER_PASSWORD)"
GRAFANA_ADMIN_PASSWORD="$(env_value GRAFANA_ADMIN_PASSWORD)"
[[ -n "$DEMO_USER_PASSWORD" && -n "$AML_USER_PASSWORD" && -n "$ITGC_USER_PASSWORD" && -n "$GRAFANA_ADMIN_PASSWORD" ]] \
  || fail "a password has no value in .env; scripts/create-env.sh adds what is missing"
export DEMO_USER_PASSWORD AML_USER_PASSWORD ITGC_USER_PASSWORD GRAFANA_ADMIN_PASSWORD
# An empty variable of the environment comes before .env's: nothing of a real repository is recorded.
export GITHUB_ITGC_TOKEN=
# ITGC-OPS-01 looks for a reconciliation of the last 26 hours; this stack is minutes old.
export RECONCILIATION_CRON="0 * * * * *"
if [[ "${DEMO_REPOSITORY_PICTURE:-false}" == true && -z "$(env_value GITHUB_ITGC_TOKEN)" ]]; then
  fail "DEMO_REPOSITORY_PICTURE needs GITHUB_ITGC_TOKEN in .env (docs/inside-the-setup.md)"
fi
if [[ -n "$(docker compose --project-name "$WORKING_PROJECT" ps --quiet --status running 2> /dev/null)" ]]; then
  fail "your stack ($WORKING_PROJECT) is running; stop it first with: docker compose stop"
fi

recording="$(mktemp -d)"
# The browser runs as the Playwright image's unprivileged user and writes the scenes here.
chmod 0777 "$recording"
trap remove_project EXIT

step "starting $PROJECT (panel, gateway, services, infrastructure)"
BUILDX_NO_DEFAULT_ATTESTATIONS=1 compose up --detach --build --wait --wait-timeout "$WAIT_SECONDS" \
  panel audit-service aml-monitor itgc-controls grafana > /dev/null
step "loading the demo data, the transfers that raise alerts and the accounts that break the access rules"
compose --profile demo run --rm demo-data > /dev/null
compose --profile demo run --rm demo-alerts > /dev/null
compose --profile demo run --rm itgc-violations seed > /dev/null

step "recording the scenes"
docker build --quiet --tag "$BROWSER_IMAGE" "$ROOT/e2e-tests/browser" > /dev/null
browser --project scenes

step "running every control again and taking the pictures"
run_controls_again "$CONTROLS_WAIT_SECONDS"
browser --project pictures --grep-invert @repository
keep_pictures "${PICTURES[@]}"

step "joining the scenes into $GIF"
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

if [[ "${DEMO_REPOSITORY_PICTURE:-false}" == true ]]; then
  step "taking the picture of ITGC-CM-01 over this repository's changes"
  GITHUB_ITGC_TOKEN="$(env_value GITHUB_ITGC_TOKEN)"
  run_controls_again "$REPOSITORY_WAIT_SECONDS"
  GITHUB_ITGC_TOKEN=
  browser --project pictures --grep @repository
  keep_pictures "${REPOSITORY_PICTURES[@]}"
fi
