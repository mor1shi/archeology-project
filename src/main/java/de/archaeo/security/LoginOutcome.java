package de.archaeo.security;

/** Результат попытки входа. */
public sealed interface LoginOutcome {
    record Success(AuthSession session) implements LoginOutcome {
    }

    record TotpRequired(int userId, String login, String displayName) implements LoginOutcome {
    }

    record Failure(Reason reason, int remainingAttempts, long lockedSeconds) implements LoginOutcome {
        public static Failure invalid(int remainingAttempts) {
            return new Failure(Reason.INVALID_CREDENTIALS, remainingAttempts, 0);
        }

        public static Failure locked(long seconds) {
            return new Failure(Reason.LOCKED, 0, seconds);
        }

        public static Failure disabled() {
            return new Failure(Reason.ACCOUNT_DISABLED, 0, 0);
        }

        public static Failure totpInvalid(int remainingAttempts) {
            return new Failure(Reason.TOTP_INVALID, remainingAttempts, 0);
        }

        public static Failure internal() {
            return new Failure(Reason.INTERNAL_ERROR, 0, 0);
        }
    }

    enum Reason {
        INVALID_CREDENTIALS,
        LOCKED,
        ACCOUNT_DISABLED,
        TOTP_INVALID,
        INTERNAL_ERROR
    }
}
