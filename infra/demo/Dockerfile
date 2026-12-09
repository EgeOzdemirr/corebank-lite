# Runs scripts/demo-data.sh inside compose (README, Demo), so the host needs neither curl nor jq. The script is mounted,
# not copied: the root .dockerignore lets only the build's sources into a context, and an edited script needs no
# rebuild.
FROM alpine:3.25.0
RUN apk add --no-cache bash curl jq && adduser -D -u 10001 demo
USER 10001
ENTRYPOINT ["bash", "/opt/demo/demo-data.sh"]
