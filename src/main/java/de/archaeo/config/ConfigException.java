package de.archaeo.config;

/** Ошибка чтения или проверки конфигурации приложения. */
public class ConfigException extends RuntimeException {
    public ConfigException(String message) {
        super(message);
    }

    public ConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
