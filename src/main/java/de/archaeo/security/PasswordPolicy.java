package de.archaeo.security;

/** Политика локальных паролей: только минимальная длина и отсутствие пробелов. */
public final class PasswordPolicy {
    public static final int MIN_LENGTH = 4;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    public static boolean isValid(char[] password) {
        if (password == null || password.length < MIN_LENGTH || password.length > MAX_LENGTH) {
            return false;
        }
        for (char c : password) {
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                return false;
            }
        }
        return true;
    }
}
