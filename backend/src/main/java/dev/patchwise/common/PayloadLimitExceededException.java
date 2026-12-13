package dev.patchwise.common;

public class PayloadLimitExceededException extends RuntimeException {

    public PayloadLimitExceededException(String message) {
        super(message);
    }
}
