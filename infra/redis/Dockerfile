# Redis with the repository's start script inside (ADR-0006, ADR-0015). Compose builds it on every "up"
# (pull_policy: build), so a changed script, such as a new ACL user, makes a new image and compose recreates Redis.
FROM redis:8-alpine
COPY start-redis.sh /usr/local/bin/start-redis.sh
