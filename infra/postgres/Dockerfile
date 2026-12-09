# The one-shot postgres-databases with the repository's script inside (ADR-0026). Compose builds it on every "up"
# (pull_policy: build), so a changed script makes a new image instead of a bind mount compose would not notice.
FROM postgres:18-alpine
COPY create-databases.sh /opt/corebank/create-databases.sh
