package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis-backed store. Each operation is one Lua script, so check and write cannot interleave with another request:
 * a claim either writes the in-progress record or returns the existing one, and completion and release compare the
 * owner token before they write (ADR-0006).
 */
@Component
class RedisIdempotencyStore implements IdempotencyStore {

    private static final RedisScript<String> CLAIM = RedisScript.of("""
            local current = redis.call('GET', KEYS[1])
            if current then
                return current
            end
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
            return false
            """, String.class);

    private static final RedisScript<Long> COMPLETE = RedisScript.of("""
            local current = redis.call('GET', KEYS[1])
            if not current then
                return 0
            end
            local record = cjson.decode(current)
            if record['state'] ~= 'IN_PROGRESS' or record['ownerToken'] ~= ARGV[1] then
                return 0
            end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """, Long.class);

    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            local current = redis.call('GET', KEYS[1])
            if not current then
                return 0
            end
            local record = cjson.decode(current)
            if record['state'] ~= 'IN_PROGRESS' or record['ownerToken'] ~= ARGV[1] then
                return 0
            end
            redis.call('DEL', KEYS[1])
            return 1
            """, Long.class);

    private static final long DONE = 1L;

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;

    RedisIdempotencyStore(StringRedisTemplate redis, JsonMapper jsonMapper) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public Optional<IdempotencyRecord> claim(String key, IdempotencyRecord inProgress, Duration lease) {
        String current = redis.execute(CLAIM, List.of(key), json(inProgress), String.valueOf(lease.toMillis()));
        return Optional.ofNullable(current).map(value -> jsonMapper.readValue(value, IdempotencyRecord.class));
    }

    @Override
    public boolean complete(String key, IdempotencyRecord completed, Duration retention) {
        Long result = redis.execute(COMPLETE, List.of(key), completed.ownerToken(), json(completed),
                String.valueOf(retention.toMillis()));
        return Long.valueOf(DONE).equals(result);
    }

    @Override
    public boolean release(String key, String ownerToken) {
        return Long.valueOf(DONE).equals(redis.execute(RELEASE, List.of(key), ownerToken));
    }

    private String json(IdempotencyRecord idempotencyRecord) {
        return jsonMapper.writeValueAsString(idempotencyRecord);
    }
}
