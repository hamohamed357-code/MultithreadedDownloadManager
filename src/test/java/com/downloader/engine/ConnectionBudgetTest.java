package com.downloader.engine;

import org.junit.jupiter.api.Test;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class ConnectionBudgetTest {
    @Test void limitsHostsAndReleasesPermits() throws Exception {
        ConnectionBudget budget = new ConnectionBudget(2, 1);
        var executor = Executors.newSingleThreadExecutor();
        try (var first = budget.acquire("https://example.org/a", () -> false);
             var other = budget.acquire("https://example.net/a", () -> false)) {
            Future<ConnectionBudget.Lease> waiting = executor.submit(() -> budget.acquire("https://example.org/b", () -> false));
            assertThrows(TimeoutException.class, () -> waiting.get(150, TimeUnit.MILLISECONDS));
            first.close();
            try (var acquired = waiting.get(2, TimeUnit.SECONDS)) { assertNotNull(acquired); }
        } finally { executor.shutdownNow(); }
    }

    @Test void cancelledWaitDoesNotConsumePermits() throws Exception {
        ConnectionBudget budget = new ConnectionBudget(1, 1);
        try (var first = budget.acquire("https://example.org/a", () -> false)) {
            assertThrows(InterruptedException.class, () -> budget.acquire("https://example.org/b", () -> true));
        }
        try (var next = budget.acquire("https://example.org/c", () -> false)) { assertNotNull(next); }
    }
}
