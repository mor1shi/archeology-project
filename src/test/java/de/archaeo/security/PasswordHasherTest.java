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
    void passwordPolicyOnlyRequiresMinimumLength() {
        assertThat(PasswordPolicy.isValid("admin".toCharArray())).isTrue();
        assertThat(PasswordPolicy.isValid("abc".toCharArray())).isFalse();
        assertThat(PasswordPolicy.isValid("abcd".toCharArray())).isTrue();
        assertThat(PasswordPolicy.isValid("ALLUPPERCASE".toCharArray())).isTrue();
        assertThat(PasswordPolicy.isValid("1234".toCharArray())).isTrue();
        assertThat(PasswordPolicy.isValid("With Space".toCharArray())).isFalse();
        assertThat(PasswordPolicy.isValid(null)).isFalse();
        assertThat(PasswordPolicy.isValid("  abcd  ".toCharArray())).isTrue();
        assertThat(PasswordPolicy.normalize("  abcd  ".toCharArray())).containsExactly('a', 'b', 'c', 'd');
    }

}
