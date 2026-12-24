# Kafka with the repository's scripts inside (ADR-0025). Compose builds it on every "up" (pull_policy: build), so a
# changed script makes a new image and compose recreates kafka and kafka-init; a bind-mounted script changed silently,
# and an existing broker kept running with the old settings. Same version as the end-to-end tests and the ITs.
FROM apache/kafka:4.3.1
COPY start-kafka.sh init-kafka.sh acls.sh kafka-calls.sh change-admin-password.sh /opt/corebank/
