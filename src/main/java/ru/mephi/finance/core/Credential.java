package ru.mephi.finance.core;

import java.util.Base64;

public record Credential(String salt, String hash) {
    static final int SALT_BYTES = 16;
    static final int HASH_BYTES = 32;

    public Credential {
        validate(salt, SALT_BYTES);
        validate(hash, HASH_BYTES);
    }

    private static void validate(String value, int size) {
        if (value == null || value.length() != ((size + 2) / 3) * 4) {
            throw new FinanceException("Некорректная запись учётных данных.");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException exception) {
            throw new FinanceException("Некорректная запись учётных данных.");
        }
        if (decoded.length != size || !Base64.getEncoder().encodeToString(decoded).equals(value)) {
            throw new FinanceException("Некорректная запись учётных данных.");
        }
    }
}
