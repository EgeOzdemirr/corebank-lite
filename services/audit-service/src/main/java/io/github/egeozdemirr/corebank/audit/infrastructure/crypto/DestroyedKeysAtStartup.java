package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.audit.application.RecordDestroyedKeysService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/** Puts the keys that are declared as destroyed on record when the service starts; one it still has stops the start. */
@Component
@EnableConfigurationProperties(PayloadKeyProperties.class)
class DestroyedKeysAtStartup implements ApplicationRunner {

    private final RecordDestroyedKeysService service;
    private final PayloadKeyProperties properties;

    DestroyedKeysAtStartup(RecordDestroyedKeysService service, PayloadKeyProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        service.record(properties.destroyed());
    }
}
