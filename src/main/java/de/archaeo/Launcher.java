package de.archaeo;

/**
 * Точка входа для IDE и classpath-запуска.
 *
 * <p>Java launcher отказывается запускать класс, который сам наследует
 * {@link javafx.application.Application}, если JavaFX подключён только через
 * classpath: «JavaFX runtime components are missing». Этот класс не наследует
 * Application, поэтому в IntelliJ IDEA достаточно указать его как Main Class
 * без ручного --module-path.</p>
 */
public final class Launcher {
    private Launcher() {
    }

    public static void main(String[] args) {
        App.main(args);
    }
}
