package de.archaeo.db;

import java.util.ArrayList;
import java.util.List;

/**
 * Минимальный разбор SQL-скрипта на отдельные выражения.
 *
 * <p>Используется только для undo-скриптов: они не содержат тел триггеров и
 * функций, поэтому разделитель {@code ;} внутри {@code BEGIN ... END} не
 * поддерживается. Кавычки, комментарии и PostgreSQL dollar-quoting
 * учитываются.</p>
 */
public final class SqlScript {
    private SqlScript() {
    }

    public static List<String> split(String script) {
        List<String> statements = new ArrayList<>();
        if (script == null || script.isBlank()) {
            return statements;
        }
        StringBuilder current = new StringBuilder();
        int i = 0;
        char quote = 0;
        String dollarTag = null;

        while (i < script.length()) {
            char c = script.charAt(i);

            if (dollarTag != null) {
                if (script.startsWith(dollarTag, i)) {
                    current.append(dollarTag);
                    i += dollarTag.length();
                    dollarTag = null;
                } else {
                    current.append(c);
                    i++;
                }
                continue;
            }

            if (quote != 0) {
                current.append(c);
                if (c == quote) {
                    if (i + 1 < script.length() && script.charAt(i + 1) == quote) {
                        current.append(quote);
                        i += 2;
                        continue;
                    }
                    quote = 0;
                }
                i++;
                continue;
            }

            if (c == '-' && i + 1 < script.length() && script.charAt(i + 1) == '-') {
                while (i < script.length() && script.charAt(i) != '\n') {
                    i++;
                }
                current.append('\n');
                continue;
            }

            if (c == '/' && i + 1 < script.length() && script.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < script.length() && !(script.charAt(i) == '*' && script.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(i + 2, script.length());
                current.append(' ');
                continue;
            }

            if (c == '$') {
                int end = i + 1;
                while (end < script.length() && (Character.isLetterOrDigit(script.charAt(end))
                        || script.charAt(end) == '_')) {
                    end++;
                }
                if (end < script.length() && script.charAt(end) == '$') {
                    dollarTag = script.substring(i, end + 1);
                    current.append(dollarTag);
                    i = end + 1;
                    continue;
                }
            }

            if (c == '\'' || c == '"') {
                quote = c;
                current.append(c);
                i++;
                continue;
            }

            if (c == ';') {
                addIfNotBlank(statements, current);
                current.setLength(0);
                i++;
                continue;
            }

            current.append(c);
            i++;
        }

        addIfNotBlank(statements, current);
        return statements;
    }

    private static void addIfNotBlank(List<String> statements, StringBuilder current) {
        String statement = current.toString().trim();
        if (!statement.isEmpty()) {
            statements.add(statement);
        }
    }
}
