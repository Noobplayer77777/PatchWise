package com.example.billing;

public class AuditLogger {

    public String formatEntry(String event) {
        return "[AUDIT] " + event;
    }
}
