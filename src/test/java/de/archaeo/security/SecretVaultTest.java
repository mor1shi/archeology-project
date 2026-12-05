package de.archaeo.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretVaultTest {
    @TempDir
    Path tempDir;

    @Test
    void encryptsAndDecryptsWithPersistedKey() throws Exception {
        SecretVault first = new SecretVault(tempDir);
        String encrypted = first.encrypt("totp-secret-value");

        assertThat(encrypted).startsWith("v1:");
        assertThat(Files.exists(tempDir.resolve("secrets.key"))).isTrue();

        SecretVault second = new SecretVault(tempDir);
        assertThat(second.decrypt(encrypted)).isEqualTo("totp-secret-value");
    }

    @Test
    void rejectsTamperedPayload() {
        SecretVault vault = new SecretVault(tempDir);
        String encrypted = vault.encrypt("secret");
        String tampered = encrypted.substring(0, encrypted.length() - 3) + "AAA";
        assertThatThrownBy(() -> vault.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void explicitKeyIsValidated() {
        byte[] key = new byte[32];
        SecretVault vault = new SecretVault(tempDir, key);
        assertThat(vault.decrypt(vault.encrypt("value"))).isEqualTo("value");
        assertThatThrownBy(() -> new SecretVault(tempDir, new byte[16]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
