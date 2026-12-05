package de.archaeo.security;

import de.mkammerer.argon2.Argon2;
import de.mkammerer.argon2.Argon2Factory;

/** Argon2id-хэширование паролей. Соль генерируется библиотекой. */
public final class PasswordHasher {
    public static final int DEFAULT_ITERATIONS = 3;
    public static final int DEFAULT_MEMORY_KIB = 65_536;
    public static final int DEFAULT_PARALLELISM = 1;

    private final int iterations;
    private final int memoryKib;
    private final int parallelism;

    public PasswordHasher() {
        this(DEFAULT_ITERATIONS, DEFAULT_MEMORY_KIB, DEFAULT_PARALLELISM);
    }

    public PasswordHasher(int iterations, int memoryKib, int parallelism) {
        this.iterations = iterations;
        this.memoryKib = memoryKib;
        this.parallelism = parallelism;
    }

    public String hash(char[] password) {
        Argon2 argon2 = Argon2Factory.create(Argon2Factory.Argon2Types.ARGON2id);
        try {
            return argon2.hash(iterations, memoryKib, parallelism, password);
        } finally {
            argon2.wipeArray(password);
        }
    }

    public boolean verify(String hash, char[] password) {
        if (hash == null || hash.isBlank()) {
            return false;
        }
        Argon2 argon2 = Argon2Factory.create(Argon2Factory.Argon2Types.ARGON2id);
        try {
            return argon2.verify(hash, password);
        } catch (RuntimeException e) {
            return false;
        } finally {
            argon2.wipeArray(password);
        }
    }

    public boolean needsRehash(String hash) {
        Argon2 argon2 = Argon2Factory.create(Argon2Factory.Argon2Types.ARGON2id);
        try {
            return argon2.needsRehash(hash, iterations, memoryKib, parallelism);
        } catch (RuntimeException e) {
            return true;
        }
    }
}
