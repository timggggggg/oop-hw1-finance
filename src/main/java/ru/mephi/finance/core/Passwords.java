package ru.mephi.finance.core;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Passwords {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int ITERATIONS = 600_000;

    private Passwords() {
    }

    static Credential create(String password) {
        if (password == null || password.isBlank() || password.length() < 6 || password.length() > 128) {
            throw new FinanceException("Пароль должен содержать от 6 до 128 символов и хотя бы один непробельный символ.");
        }
        byte[] salt = new byte[Credential.SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] hash = hash(password, salt);
        try {
            return new Credential(Base64.getEncoder().encodeToString(salt), Base64.getEncoder().encodeToString(hash));
        } finally {
            Arrays.fill(hash, (byte) 0);
        }
    }

    static boolean matches(String password, Credential credential) {
        if (password == null || password.isBlank() || password.length() < 6 || password.length() > 128) {
            return false;
        }
        byte[] salt = Base64.getDecoder().decode(credential.salt());
        byte[] expected = Base64.getDecoder().decode(credential.hash());
        byte[] actual = hash(password, salt);
        try {
            return MessageDigest.isEqual(actual, expected);
        } finally {
            Arrays.fill(expected, (byte) 0);
            Arrays.fill(actual, (byte) 0);
        }
    }

    private static byte[] hash(String password, byte[] salt) {
        char[] characters = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(characters, salt, ITERATIONS, Credential.HASH_BYTES * Byte.SIZE);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Хеширование пароля недоступно.", exception);
        } finally {
            spec.clearPassword();
            Arrays.fill(characters, '\0');
        }
    }
}
