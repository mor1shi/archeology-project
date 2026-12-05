-- V16: 2FA удалена из приложения; столбцы TOTP больше не используются.
ALTER TABLE app_user DROP COLUMN totp_secret_enc;
ALTER TABLE app_user DROP COLUMN totp_enabled;
