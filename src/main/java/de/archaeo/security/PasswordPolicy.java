package de.archaeo.security;

/** Политика локальных паролей: только минимальная длина и отсутствие пробелов. */
public final class PasswordPolicy {
    public static final int MIN_LENGTH = 4;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    /** Убирает ведущие и завершающие пробелы: они не должны считаться частью пароля. */
    public static char[] normalize(char[] password) {
        if (password == null) {
            return new char[0];
        }
        String value = new String(password).trim();
        return value.toCharArray();
    }

    public static boolean isValid(char[] password) {
        char[] value = normalize(password);
        if (value.length < MIN_LENGTH || value.length > MAX_LENGTH) {
            return false;
        }
        for (char c : value) {
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                return false;
            }
        }
        return true;
    }
}
