#!/bin/sh
# Stops the container before nginx starts when a setting is missing or malformed (ADR-0022). The values end up in a
# response header and in /config.json, so only plain addresses and names pass: no quotes, spaces, semicolons or lines.
set -eu

ADDRESS='^https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?$'
ADDRESS_WITH_PATH='^https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~-]+)*$'
NAME='^[A-Za-z0-9_-]{1,64}$'
IPV4_ADDRESS='^[0-9]{1,3}(\.[0-9]{1,3}){3}$'

require() { # require <setting> <its value> <pattern> <example>
    setting=$1
    value=$2
    pattern=$3
    example=$4
    if [ "$(printf '%s' "$value" | wc -l)" -ne 0 ] || ! printf '%s' "$value" | grep -Eq "$pattern"; then
        echo "$0: set $setting, e.g. $example" >&2
        exit 1
    fi
}

require PANEL_KEYCLOAK_URL "${PANEL_KEYCLOAK_URL:-}" "$ADDRESS_WITH_PATH" "http://localhost:8180"
require PANEL_GATEWAY_URL "${PANEL_GATEWAY_URL:-}" "$ADDRESS" "http://gateway:8083"
require PANEL_KEYCLOAK_REALM "${PANEL_KEYCLOAK_REALM:-}" "$NAME" "corebank"
require PANEL_KEYCLOAK_CLIENT_ID "${PANEL_KEYCLOAK_CLIENT_ID:-}" "$NAME" "corebank-panel"
require PANEL_DNS_RESOLVER "${PANEL_DNS_RESOLVER:-}" "$IPV4_ADDRESS" "127.0.0.11"
