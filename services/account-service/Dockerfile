# Runtime image of account-service, built by the end-to-end tests (e2e-tests, ./mvnw -Pe2e). It needs the jar first:
# ./mvnw -pl services/account-service -am package -DskipTests, then docker build services/account-service.
FROM eclipse-temurin:21-jre-noble

# A fixed non-root user. The jar belongs to root and is only readable, and nothing else is written, so the image also
# runs under an arbitrary UID in group 0 (OpenShift's restricted policy).
RUN useradd --uid 10001 --gid 0 --no-create-home --shell /usr/sbin/nologin corebank
WORKDIR /app
COPY target/*.jar /app/app.jar
USER 10001
EXPOSE 8080 9090
# Sized by the container's memory limit, not the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
