package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.github.egeozdemirr.corebank.audit.application.RecordDestroyedKeysService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class DestroyedKeysAtStartupTest {

    private final RecordDestroyedKeysService service = mock();
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withBean(RecordDestroyedKeysService.class, () -> service)
            .withUserConfiguration(DestroyedKeysAtStartup.class);

    @Test
    void theDeclaredKeys_arePutOnRecord() {
        assertRecorded("1,3", List.of(1, 3));
    }

    /** As compose passes the variable when nobody has set it. */
    @Test
    void anEmptySetting_declaresNone() {
        assertRecorded("", List.of());
    }

    /** The service must not start and let a mistyped declaration pass for one. */
    @Test
    void whatIsNoKeyId_stopsTheStart() {
        context.withPropertyValues("corebank.audit.payload-keys.destroyed=one")
                .run(started -> assertThat(started).hasFailed());
    }

    private void assertRecorded(String setting, List<Integer> keyIds) {
        context.withPropertyValues("corebank.audit.payload-keys.destroyed=" + setting).run(started -> {
            started.getBean(DestroyedKeysAtStartup.class).run(new DefaultApplicationArguments());
            verify(service).record(keyIds);
        });
    }
}
