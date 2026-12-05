package de.archaeo.util;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.regex.Pattern;

/**
 * Маскирует email и похожие на учётные данные фрагменты в текстовых логах.
 * Полные ПДн в аудит и логи не попадают; это дополнительная защита.
 */
public final class MaskingMessageConverter extends ClassicConverter {
    private static final Pattern EMAIL = Pattern.compile(
            "([A-Za-z0-9._%+-]{1,64})@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final Pattern PASSWORD = Pattern.compile(
            "(?i)(password|passwd|pwd|token|secret)\\s*[=:]\\s*[^\\s,;]+");

    @Override
    public String convert(ILoggingEvent event) {
        String message = event.getFormattedMessage();
        if (message == null) {
            return "";
        }
        message = EMAIL.matcher(message).replaceAll("***@$2");
        message = PASSWORD.matcher(message).replaceAll("$1=***");
        return message;
    }
}
