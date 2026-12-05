package de.archaeo.security;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Сведения о локальном клиенте для аудита. */
public final class ClientInfo {
    private static volatile String host;

    private ClientInfo() {
    }

    public static String host() {
        String value = host;
        if (value == null) {
            try {
                value = InetAddress.getLocalHost().getHostName();
            } catch (UnknownHostException e) {
                value = System.getProperty("user.name", "unknown-host");
            }
            host = value;
        }
        return value;
    }

    public static String ip() {
        return "127.0.0.1";
    }
}
