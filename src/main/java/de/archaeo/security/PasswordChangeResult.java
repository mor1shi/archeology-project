package de.archaeo.security;

/** Ошибки смены пароля. */
public enum PasswordChangeResult {
    SUCCESS,
    CURRENT_PASSWORD_WRONG,
    WEAK_PASSWORD,
    USER_NOT_FOUND
}
