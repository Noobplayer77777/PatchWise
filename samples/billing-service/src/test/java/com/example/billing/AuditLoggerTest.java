package com.example.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class AuditLoggerTest {

    @Test
    void formatsAuditEntry() {
        AuditLogger logger = new AuditLogger();
        assertEquals("[AUDIT] login", logger.formatEntry("login"));
    }
}
