# The management panel (ADR-0022): built with Node, served by nginx as an unprivileged user (uid 101) on port 8080.
# Settings are read when the container starts, so the same image runs everywhere:
#   PANEL_KEYCLOAK_URL  Keycloak as the browser reaches it, e.g. http://localhost:8180 (required)
#   PANEL_GATEWAY_URL   the gateway as this container reaches it, e.g. http://gateway:8083 (required)
#   PANEL_KEYCLOAK_REALM, PANEL_KEYCLOAK_CLIENT_ID  default corebank and corebank-panel (ADR-0020)
#   PANEL_DNS_RESOLVER  the DNS server that resolves the gateway's name, default Docker's own, 127.0.0.11 (ADR-0024)
# Same Node version as .nvmrc (CI and local runs).
FROM node:24.23.0-alpine AS build
ENV NG_CLI_ANALYTICS=false
WORKDIR /panel
COPY package.json package-lock.json ./
# No dependency's install script runs; nothing here needs one (CI job "Panel (Angular)" says which packages have one).
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY angular.json tsconfig.json tsconfig.app.json ./
COPY public public
COPY src src
RUN npx ng build

FROM nginxinc/nginx-unprivileged:1.30.6-alpine
ENV NGINX_ENVSUBST_FILTER=^PANEL_ \
    PANEL_KEYCLOAK_REALM=corebank \
    PANEL_KEYCLOAK_CLIENT_ID=corebank-panel \
    PANEL_DNS_RESOLVER=127.0.0.11
# The image's own server would answer next to the panel's; nginx's user owns the directory.
RUN rm /etc/nginx/conf.d/default.conf
# Executable as git keeps it. No --chmod: the end-to-end tests build this image without BuildKit (Testcontainers), and
# nginx skips a script that is not executable, which the smoke test's refusal checks would catch.
COPY docker/05-require-panel-settings.sh /docker-entrypoint.d/
COPY nginx/ /etc/nginx/templates/
COPY --from=build /panel/dist/panel/browser /usr/share/nginx/html
EXPOSE 8080
