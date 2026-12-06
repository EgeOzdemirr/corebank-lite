package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import java.time.Duration;
import java.util.Base64;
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
 *
 * <p>The scripts read only {@code state} and {@code ownerToken}, so those stay readable. The fingerprint and the
 * stored response, which holds the transfer with both IBANs and the beneficiary's name, are sealed: encrypted and
 * bound to the record's key, so a sealed part copied to another key does not decrypt (ADR-0014).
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
    private final FieldCipher cipher;

    RedisIdempotencyStore(StringRedisTemplate redis, JsonMapper jsonMapper, FieldCipher cipher) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.cipher = cipher;
    }

    @Override
    public Optional<IdempotencyRecord> claim(String key, IdempotencyRecord inProgress, Duration lease) {
        String current = redis.execute(CLAIM, List.of(key), stored(key, inProgress),
                String.valueOf(lease.toMillis()));
        return Optional.ofNullable(current).map(value -> unsealed(key, value));
    }

    @Override
    public boolean complete(String key, IdempotencyRecord completed, Duration retention) {
        Long result = redis.execute(COMPLETE, List.of(key), completed.ownerToken(), stored(key, completed),
                String.valueOf(retention.toMillis()));
        return Long.valueOf(DONE).equals(result);
    }

    @Override
    public boolean release(String key, String ownerToken) {
        return Long.valueOf(DONE).equals(redis.execute(RELEASE, List.of(key), ownerToken));
    }

    private String stored(String key, IdempotencyRecord idempotencyRecord) {
        String sealedPart = jsonMapper.writeValueAsString(
                new SealedPart(idempotencyRecord.fingerprint(), idempotencyRecord.response()));
        byte[] ciphertext = cipher.encrypt(sealedPart, ProtectedColumn.IDEMPOTENCY_RECORD, key);
        return jsonMapper.writeValueAsString(new StoredRecord(idempotencyRecord.state(),
                idempotencyRecord.ownerToken(), Base64.getEncoder().encodeToString(ciphertext)));
    }

    private IdempotencyRecord unsealed(String key, String value) {
        StoredRecord stored = jsonMapper.readValue(value, StoredRecord.class);
        SealedPart sealedPart = jsonMapper.readValue(cipher.decrypt(Base64.getDecoder().decode(stored.sealed()),
                ProtectedColumn.IDEMPOTENCY_RECORD, key), SealedPart.class);
        return new IdempotencyRecord(stored.state(), sealedPart.fingerprint(), stored.ownerToken(),
                sealedPart.response());
    }

    /** The value in Redis: what the Lua scripts compare, readable, and the rest as base64 ciphertext. */
    record StoredRecord(IdempotencyRecord.State state, String ownerToken, String sealed) {
    }

    /** The encrypted part of a record; {@code response} is null while the request is in progress. */
    record SealedPart(String fingerprint, StoredResponse response) {
    }
}
