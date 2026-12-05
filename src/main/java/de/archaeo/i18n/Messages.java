package de.archaeo.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Properties;

/** Простая локализация RU/EN без перезапуска: контроллеры пересоздаются. */
public final class Messages {
    private final Properties russian = load("ru");
    private final Properties english = load("en");
    private Locale locale;

    public Messages(String languageCode) {
        this.locale = "en".equalsIgnoreCase(languageCode) ? Locale.ENGLISH : Locale.of("ru");
        Locale.setDefault(locale);
    }

    private static Properties load(String code) {
        Properties properties = new Properties();
        String resource = "/i18n/messages_" + code + ".properties";
        try (InputStream in = Messages.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Не найден " + resource);
            }
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось прочитать " + resource, e);
        }
        return properties;
    }

    public String get(String key) {
        String value = properties().getProperty(key);
        return value == null ? key : value;
    }

    public String format(String key, Object... arguments) {
        try {
            return new MessageFormat(get(key), locale).format(arguments);
        } catch (RuntimeException e) {
            return get(key);
        }
    }

    public void setLanguage(String languageCode) {
        this.locale = "en".equalsIgnoreCase(languageCode) ? Locale.ENGLISH : Locale.of("ru");
        Locale.setDefault(locale);
    }

    public boolean isRussian() {
        return !Locale.ENGLISH.getLanguage().equals(locale.getLanguage());
    }

    public String languageCode() {
        return isRussian() ? "ru" : "en";
    }

    public String otherLanguageCode() {
        return isRussian() ? "en" : "ru";
    }

    public Locale locale() {
        return locale;
    }

    private Properties properties() {
        return isRussian() ? russian : english;
    }
}
