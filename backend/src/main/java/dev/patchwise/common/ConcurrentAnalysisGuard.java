package dev.patchwise.common;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Prevents duplicate concurrent ingestion or analysis jobs on the same repository key.
 */
@Component
public class ConcurrentAnalysisGuard {

    private final Set<String> activeKeys = ConcurrentHashMap.newKeySet();

    public <T> T runExclusive(String key, Supplier<T> action) {
        if (!activeKeys.add(key)) {
            throw new ConcurrentAnalysisException(key);
        }
        try {
            return action.get();
        } finally {
            activeKeys.remove(key);
        }
    }

    public boolean tryAcquire(String key) {
        return activeKeys.add(key);
    }

    public void release(String key) {
        activeKeys.remove(key);
    }
}
