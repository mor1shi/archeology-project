package de.archaeo.service;

import de.archaeo.db.DatabaseKind;
import de.archaeo.security.SecretVault;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Конфигурация внешних источников; API-ключи хранятся только в AES-GCM. */
public final class ApiConfigService {
    private final DataSource dataSource;
    private final DatabaseKind kind;
    private final SecretVault vault;

    public ApiConfigService(DataSource dataSource, DatabaseKind kind, SecretVault vault) {
        this.dataSource = dataSource;
        this.kind = kind;
        this.vault = vault;
    }

    public List<ApiConfig> list() {
        String sql = "SELECT source, base_url, api_key_enc, timeout_s, retries, rate_limit_per_min, enabled "
                + "FROM api_config ORDER BY source";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            List<ApiConfig> result = new ArrayList<>();
            while (rs.next()) {
                result.add(new ApiConfig(rs.getString(1), rs.getString(2),
                        rs.getString(3) != null, rs.getInt(4), rs.getInt(5), rs.getInt(6),
                        rs.getInt(7) == 1));
            }
            return result;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать настройки API", e);
        }
    }

    public void update(String source, String baseUrl, String apiKey, int timeoutSeconds,
                       int retries, int rateLimit, boolean enabled) {
        String sql = "UPDATE api_config SET base_url = ?, timeout_s = ?, retries = ?, "
                + "rate_limit_per_min = ?, enabled = ?, updated_at = "
                + (kind == DatabaseKind.POSTGRES ? "CURRENT_TIMESTAMP" : "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')")
                + (apiKey == null || apiKey.isBlank() ? "" : ", api_key_enc = ?")
                + " WHERE source = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            statement.setString(index++, baseUrl);
            statement.setInt(index++, Math.max(1, timeoutSeconds));
            statement.setInt(index++, Math.max(0, Math.min(10, retries)));
            statement.setInt(index++, Math.max(1, rateLimit));
            statement.setBoolean(index++, enabled);
            if (apiKey != null && !apiKey.isBlank()) {
                statement.setString(index++, vault.encrypt(apiKey));
            }
            statement.setString(index, source);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось сохранить настройки API: " + e.getMessage(), e);
        }
    }

    public String apiKey(String source) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT api_key_enc FROM api_config WHERE source = ?")) {
            statement.setString(1, source);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next() || rs.getString(1) == null) {
                    return null;
                }
                return vault.decrypt(rs.getString(1));
            }
        } catch (SQLException e) {
            return null;
        }
    }

    public ApiConfig get(String source) {
        return list().stream().filter(config -> config.source().equals(source)).findFirst().orElse(null);
    }

    public record ApiConfig(String source, String baseUrl, boolean keyConfigured, int timeoutSeconds,
                            int retries, int rateLimitPerMinute, boolean enabled) {
    }
}
