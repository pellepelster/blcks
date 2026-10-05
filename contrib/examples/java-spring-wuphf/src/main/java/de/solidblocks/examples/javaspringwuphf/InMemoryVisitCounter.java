package de.solidblocks.examples.javaspringwuphf;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile(ExampleApplication.MEMORY_PROFILE)
public class InMemoryVisitCounter implements VisitCounter {

    private static final StorageBackend STORAGE =
            new StorageBackend(
                    "memory",
                    "In memory",
                    "No database is linked, thus the count stays in this process. A restart starts"
                            + " it again at zero, and two instances count separately.",
                    false,
                    false,
                    Map.of());

    private final AtomicLong visits = new AtomicLong();

    @Override
    public long recordVisit() {
        return visits.incrementAndGet();
    }

    @Override
    public StorageBackend storage() {
        return STORAGE;
    }
}
