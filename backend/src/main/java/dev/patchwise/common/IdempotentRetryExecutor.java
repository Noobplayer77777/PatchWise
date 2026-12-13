package dev.patchwise.common;

import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Retries only safe, idempotent operations with bounded attempts and short backoff.
 */
@Component
public class IdempotentRetryExecutor {

    public <T> T executeWithRetry(int maxAttempts, long backoffMs, Supplier<T> operation) {
        int attempts = Math.max(1, maxAttempts);
        RuntimeException lastException = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return operation.get();
            } catch (RuntimeException ex) {
                lastException = ex;
                if (attempt < attempts && backoffMs > 0) {
                    try {
                        Thread.sleep(backoffMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw ex;
                    }
                }
            }
        }
        throw lastException;
    }
}
