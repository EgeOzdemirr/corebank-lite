package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import io.lettuce.core.resource.Transports;
import io.netty.channel.socket.SocketChannel;
import io.netty.resolver.dns.DefaultDnsCache;
import io.netty.resolver.dns.DefaultDnsCnameCache;
import io.netty.resolver.dns.DnsAddressResolverGroup;
import io.netty.resolver.dns.DnsNameResolverBuilder;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Caps how long the Redis client keeps Redis's address (ADR-0024). Lettuce resolves with Netty's own DNS resolver,
 * which keeps an answer for its TTL, ten minutes with Docker's DNS: a Redis container recreated at a new address was
 * called at the old one until then, and every transfer write got 503 because the idempotency store was unreachable
 * (ADR-0006). Built as Lettuce builds its default resolver, with only the cache times changed.
 */
@Configuration(proxyBeanMethods = false)
public class RedisAddressCacheConfig {

    private static final int NO_MINIMUM_SECONDS = 0;
    private static final int NO_NEGATIVE_CACHE_SECONDS = 0;
    private static final int AT_LEAST_ONE_SECOND = 1;

    @Bean
    ClientResourcesBuilderCustomizer redisAddressCacheLimit(
            @Value("${corebank.transfer.redis.address-cache-max-time-to-live}") Duration maxTimeToLive) {
        int maxSeconds = (int) Math.max(AT_LEAST_ONE_SECOND, maxTimeToLive.toSeconds());
        return builder -> builder.addressResolverGroup(new DnsAddressResolverGroup(new DnsNameResolverBuilder()
                .datagramChannelType(Transports.datagramChannelClass())
                .socketChannelType(Transports.socketChannelClass().asSubclass(SocketChannel.class))
                .cnameCache(new DefaultDnsCnameCache(NO_MINIMUM_SECONDS, maxSeconds))
                .resolveCache(new DefaultDnsCache(NO_MINIMUM_SECONDS, maxSeconds, NO_NEGATIVE_CACHE_SECONDS))));
    }
}
