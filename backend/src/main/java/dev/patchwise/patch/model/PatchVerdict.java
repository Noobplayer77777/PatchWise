package dev.patchwise.patch.model;

public enum PatchVerdict {
    VERIFIED,
    COMPILES_ONLY,
    TEST_FAILURE,
    DOES_NOT_COMPILE,
    NOT_APPLIED,
    REJECTED
}
