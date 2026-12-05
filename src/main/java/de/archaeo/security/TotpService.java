package de.archaeo.security;

import dev.samstevens.totp.code.CodeGenerator;
import dev.samstevens.totp.code.CodeVerifier;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.DefaultCodeVerifier;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.time.SystemTimeProvider;
import dev.samstevens.totp.time.TimeProvider;

import java.time.Instant;

/** Проверка TOTP-кодов. */
public final class TotpService {
    private final TimeProvider timeProvider = new SystemTimeProvider();

    public boolean verify(String secret, String code) {
        if (secret == null || secret.isBlank() || code == null || !code.matches("\\d{6}")) {
            return false;
        }
        CodeGenerator generator = new DefaultCodeGenerator();
        CodeVerifier verifier = new DefaultCodeVerifier(generator, timeProvider);
        try {
            return verifier.isValidCode(secret, code);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public String generateSecret() {
        return new DefaultSecretGenerator().generate();
    }

    /** Генерация кода для тестов и первичной настройки 2FA. */
    public String codeFor(String secret, Instant at) {
        try {
            return new DefaultCodeGenerator().generate(secret, at.getEpochSecond() / 30);
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось сгенерировать TOTP-код", e);
        }
    }
}
