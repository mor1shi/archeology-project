package de.archaeo.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * AES-256-GCM для секретов (API-ключи и пароль сервера синхронизации).
 *
 * <p>Ключ берётся из ARCHAEO_SECRET_KEY (Base64, 32 байта) или создаётся
 * в {@code dataDir/secrets.key} с правами 600. В Windows-сборке ключ будет
 * перенесён в Credential Manager; интерфейс класса от этого не меняется.</p>
 */
public final class SecretVault {
    private static final Logger log = LoggerFactory.getLogger(SecretVault.class);
    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int KEY_BYTES = 32;
    private static final int TAG_BITS = 128;

    private final Path keyFile;
    private final SecureRandom random = new SecureRandom();
    private volatile byte[] key;

    public SecretVault(Path dataDir) {
        this(dataDir, null);
    }

    public SecretVault(Path dataDir, byte[] explicitKey) {
        this.keyFile = dataDir.resolve("secrets.key");
        if (explicitKey != null) {
            if (explicitKey.length != KEY_BYTES) {
                throw new IllegalArgumentException("Ключ AES-256 должен быть длиной 32 байта");
            }
            this.key = explicitKey.clone();
        }
    }

    public String encrypt(String plainText) {
        if (plainText == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(), "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось зашифровать секрет", e);
        }
    }

    public String decrypt(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        if (!encoded.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Неизвестный формат секрета");
        }
        byte[] combined = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
        if (combined.length <= IV_BYTES) {
            throw new IllegalArgumentException("Повреждённый секрет");
        }
        try {
            byte[] iv = Arrays.copyOfRange(combined, 0, IV_BYTES);
            byte[] cipherText = Arrays.copyOfRange(combined, IV_BYTES, combined.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(), "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось расшифровать секрет", e);
        }
    }

    private byte[] key() {
        byte[] existing = key;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (key == null) {
                key = loadOrCreateKey();
            }
            return key;
        }
    }

    private byte[] loadOrCreateKey() {
        String fromEnv = System.getenv("ARCHAEO_SECRET_KEY");
        if (fromEnv != null && !fromEnv.isBlank()) {
            byte[] decoded = Base64.getDecoder().decode(fromEnv);
            if (decoded.length != KEY_BYTES) {
                throw new IllegalStateException("ARCHAEO_SECRET_KEY должен содержать 32 байта в Base64");
            }
            return decoded;
        }
        try {
            Files.createDirectories(keyFile.getParent());
            if (Files.exists(keyFile)) {
                byte[] loaded = Files.readAllBytes(keyFile);
                if (loaded.length != KEY_BYTES) {
                    throw new IllegalStateException("Файл ключа повреждён: " + keyFile);
                }
                return loaded;
            }
            byte[] generated = new byte[KEY_BYTES];
            random.nextBytes(generated);
            Files.write(keyFile, generated);
            try {
                Files.setPosixFilePermissions(keyFile, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
                // Windows: ACL выставляется установщиком/ОС.
            }
            log.info("Создан локальный ключ шифрования {}", keyFile);
            return generated;
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось получить ключ шифрования " + keyFile, e);
        }
    }
}
