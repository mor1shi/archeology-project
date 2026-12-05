package de.archaeo.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordHasherTest {
    private final PasswordHasher hasher = new PasswordHasher(2, 8_192, 1);

    @Test
    void hashesAndVerifiesWithoutKeepingPlainText() {
        char[] password = "Secret#12345".toCharArray();
        String hash = hasher.hash(password);

        assertThat(hash).startsWith("$argon2id$");
        assertThat(password).containsOnly('\0');
        assertThat(hasher.verify(hash, "Secret#12345".toCharArray())).isTrue();
        assertThat(hasher.verify(hash, "secret#12345".toCharArray())).isFalse();
        assertThat(hasher.verify("", "Secret#12345".toCharArray())).isFalse();
    }

    @Test
    void passwordPolicyRequiresComplexity() {
        assertThat(PasswordPolicy.isValid("Admin#2026".toCharArray())).isTrue();
        assertThat(PasswordPolicy.isValid("short#1A".toCharArray())).isFalse();
        assertThat(PasswordPolicy.isValid("alllowercase1#".toCharArray())).isFalse();
        assertThat(PasswordPolicy.isValid("ALLUPPERCASE1#".toCharArray())).isFalse();
        assertThat(PasswordPolicy.isValid("NoDigitsHere#".toCharArray())).isFalse();
        assertThat(PasswordPolicy.isValid("NoSpecial1234".toCharArray())).isFalse();
        assertThat(PasswordPolicy.isValid("With Space1#".toCharArray())).isFalse();
    }
}
