# Kafka with the repository's scripts inside (ADR-0025). Compose builds it on every "up" (pull_policy: build), so a
# changed script makes a new image and compose recreates kafka and kafka-init; a bind-mounted script changed silently,
# and an existing broker kept running with the old settings. Same version as the end-to-end tests and the ITs.
FROM apache/kafka:4.3.1 AS kafka

# The set-up's client (setup/), compiled against the Kafka client it runs with. Only its classes reach the image.
FROM eclipse-temurin:21-jdk-noble AS setup
COPY --from=kafka /opt/kafka/libs /libs
COPY setup/src/main/java /sources
RUN find /sources -name '*.java' > /tmp/sources && javac --release 21 -cp '/libs/*' -d /classes @/tmp/sources

FROM kafka
COPY start-kafka.sh init-kafka.sh acls.sh change-admin-password.sh /opt/corebank/
COPY --from=setup /classes /opt/corebank/setup
