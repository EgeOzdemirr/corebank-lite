# Runtime image of open-banking-service, built by the end-to-end tests (e2e-tests, ./mvnw -Pe2e). It needs the
# jar first: ./mvnw -pl services/open-banking-service -am package -DskipTests, then
# docker build services/open-banking-service.
# docker compose builds the same image from source with the root Dockerfile (ADR-0024); apart from the jar's COPY its
# lines must stay those of the root's runtime and open-banking-service stages (scripts/check-service-images.sh).
FROM eclipse-temurin:21-jre-noble

# A fixed non-root user. The jar belongs to root and is only readable, and nothing else is written, so the image also
# runs under an arbitrary UID in group 0 (OpenShift's restricted policy).
RUN useradd --uid 10001 --gid 0 --no-create-home --shell /usr/sbin/nologin corebank
WORKDIR /app
USER 10001
# The management port (health, Prometheus) listens on every interface inside the container; who may reach it is the
# network's decision (ADR-0018). Local runs outside a container bind it to the loopback interface only.
ENV MANAGEMENT_BIND_ADDRESS=0.0.0.0
# Sized by the container's memory limit, not the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
EXPOSE 8084 8095
COPY target/*.jar /app/app.jar
