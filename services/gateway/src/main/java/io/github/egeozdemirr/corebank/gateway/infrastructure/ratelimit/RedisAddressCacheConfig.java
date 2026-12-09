package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import io.github.egeozdemirr.corebank.gateway.infrastructure.routing.ServiceAddressProperties;
import io.lettuce.core.resource.Transports;
import io.netty.channel.socket.SocketChannel;
import io.netty.resolver.dns.DefaultDnsCache;
import io.netty.resolver.dns.DefaultDnsCnameCache;
import io.netty.resolver.dns.DnsAddressResolverGroup;
import io.netty.resolver.dns.DnsNameResolverBuilder;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Caps how long the Redis client keeps Redis's address (ADR-0024), as the routes do for the services'. Lettuce resolves
 * with Netty's own DNS resolver, which keeps an answer for its TTL, ten minutes with Docker's DNS: a Redis container
 * recreated at a new address was called at the old one until then, and the limits failed open meanwhile. Built as
 * Lettuce builds its default resolver, with only the cache times changed.
 */
@Configuration(proxyBeanMethods = false)
public class RedisAddressCacheConfig {

    private static final int NO_MINIMUM_SECONDS = 0;
    private static final int NO_NEGATIVE_CACHE_SECONDS = 0;
    private static final int AT_LEAST_ONE_SECOND = 1;

    @Bean
    ClientResourcesBuilderCustomizer redisAddressCacheLimit(ServiceAddressProperties properties) {
        int maxSeconds = (int) Math.max(AT_LEAST_ONE_SECOND, properties.cacheMaxTimeToLive().toSeconds());
        return builder -> builder.addressResolverGroup(new DnsAddressResolverGroup(new DnsNameResolverBuilder()
                .datagramChannelType(Transports.datagramChannelClass())
                .socketChannelType(Transports.socketChannelClass().asSubclass(SocketChannel.class))
                .cnameCache(new DefaultDnsCnameCache(NO_MINIMUM_SECONDS, maxSeconds))
                .resolveCache(new DefaultDnsCache(NO_MINIMUM_SECONDS, maxSeconds, NO_NEGATIVE_CACHE_SECONDS))));
    }
}
