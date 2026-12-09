# Keycloak with the realm inside (ADR-0012). Compose builds it on every "up" (pull_policy: build), so a changed realm
# makes a new image and compose recreates Keycloak, which imports it; nothing else is persisted (development mode).
FROM quay.io/keycloak/keycloak:26.8.2
COPY realm-export.json /opt/keycloak/data/import/
