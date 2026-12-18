package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import java.time.Duration;
import org.apache.kafka.streams.state.KeyValueBytesStoreSupplier;
import org.apache.kafka.streams.state.Stores;
import org.apache.kafka.streams.state.WindowBytesStoreSupplier;

/**
 * Where detection keeps its state. Both kinds keep a changelog, so what the stores hold and what a restart restores is
 * the same; only the local copy differs.
 */
enum DetectionStores {

    /** On disk (RocksDB): the service's, so a restarted instance restores only what it missed. */
    PERSISTENT {
        @Override
        WindowBytesStoreSupplier windowStore(String name, Duration retention) {
            return Stores.persistentWindowStore(name, retention, retention, false);
        }

        @Override
        KeyValueBytesStoreSupplier keyValueStore(String name) {
            return Stores.persistentKeyValueStore(name);
        }
    },

    /**
     * In memory: for the labelled evaluation (docs/aml-evaluation.md), which pipes thousands of events through a test
     * driver that commits after each one, and a disk store flushes its checkpoint on every commit.
     */
    IN_MEMORY {
        @Override
        WindowBytesStoreSupplier windowStore(String name, Duration retention) {
            return Stores.inMemoryWindowStore(name, retention, retention, false);
        }

        @Override
        KeyValueBytesStoreSupplier keyValueStore(String name) {
            return Stores.inMemoryKeyValueStore(name);
        }
    };

    /** A store of one value per key and window; the windows are as long as the retention. */
    abstract WindowBytesStoreSupplier windowStore(String name, Duration retention);

    abstract KeyValueBytesStoreSupplier keyValueStore(String name);
}
