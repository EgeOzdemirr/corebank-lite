# syntax=docker/dockerfile:1
# The services built from source inside Docker (ADR-0024): docker compose builds one target of this file per
# service, so a host needs nothing but Docker. The end-to-end tests build services/<name>/Dockerfile from a jar instead;
# scripts/check-service-images.sh keeps the runtime lines of both the same.

# Empty unless a build names a context "maven-seed": CI hands over the Maven repository its dependencies job resolved
# (compose.ci.yml), so the build downloads nothing from Maven Central there (ADR-0017).
FROM scratch AS maven-seed

# One Maven run builds every service. The cache mount keeps the dependencies and Maven itself between builds; the tests
# and quality gates run in CI (./mvnw verify), not here. "locked": parallel builds never write the repository at once.
FROM eclipse-temurin:21-jdk-noble AS build
# CI sets "--offline" together with the seed, so a missing artifact fails at once instead of being downloaded.
ARG MAVEN_OFFLINE=""
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    --mount=type=bind,from=maven-seed,target=/maven-seed \
    cp -a /maven-seed/. /root/.m2/ && \
    ./mvnw --batch-mode --quiet ${MAVEN_OFFLINE} package -DskipTests -Dcheckstyle.skip --also-make --projects \
      :account-service,:transfer-service,:audit-service,:notification-service,:open-banking-service,:gateway,:aml-monitor,:itgc-controls,:synthetic-generator

# A fixed non-root user. The jar belongs to root and is only readable, and nothing else is written, so the image also
# runs under an arbitrary UID in group 0 (OpenShift's restricted policy).
FROM eclipse-temurin:21-jre-noble AS runtime
RUN useradd --uid 10001 --gid 0 --no-create-home --shell /usr/sbin/nologin corebank
WORKDIR /app
USER 10001
# The management port (health, Prometheus) listens on every interface inside the container; who may reach it is the
# network's decision (ADR-0018). Local runs outside a container bind it to the loopback interface only.
ENV MANAGEMENT_BIND_ADDRESS=0.0.0.0
# Sized by the container's memory limit, not the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]

FROM runtime AS account-service
EXPOSE 8080 9090 8090
COPY --from=build /workspace/services/account-service/target/*.jar /app/app.jar

FROM runtime AS transfer-service
EXPOSE 8081 9091 8091
COPY --from=build /workspace/services/transfer-service/target/*.jar /app/app.jar

FROM runtime AS audit-service
EXPOSE 8082 8092
COPY --from=build /workspace/services/audit-service/target/*.jar /app/app.jar

FROM runtime AS notification-service
EXPOSE 8094
COPY --from=build /workspace/services/notification-service/target/*.jar /app/app.jar

FROM runtime AS open-banking-service
EXPOSE 8084 8095
COPY --from=build /workspace/services/open-banking-service/target/*.jar /app/app.jar

FROM runtime AS aml-monitor
EXPOSE 8085 8096
COPY --from=build /workspace/services/aml-monitor/target/*.jar /app/app.jar

FROM runtime AS itgc-controls
EXPOSE 8086 8097
COPY --from=build /workspace/services/itgc-controls/target/*.jar /app/app.jar

FROM runtime AS gateway
EXPOSE 8083 8093
COPY --from=build /workspace/services/gateway/target/*.jar /app/app.jar

# The synthetic generator (ADR-0028): runs once, publishes, writes its labels and exits; no port. Only the standalone
# P4 project (docker-compose.p4.yml) builds it.
FROM runtime AS synthetic-generator
# The labels' directory belongs to the runtime user; a new named volume mounted on it takes that owner.
USER 0
RUN install --directory --owner 10001 --group 0 --mode 0770 /labels
USER 10001
COPY --from=build /workspace/tools/synthetic-generator/target/*-exec.jar /app/app.jar
