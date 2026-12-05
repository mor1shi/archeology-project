package de.archaeo.service;

import de.archaeo.security.AuthSession;

import javax.imageio.ImageIO;
import javax.sql.DataSource;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Локальные фотографии сущностей: проверка, копирование, обложка, превью. */
public final class PhotoService {
    public static final long MAX_SIZE = 10L * 1024 * 1024;

    private final DataSource dataSource;
    private final Path dataDir;
    private final AuditService audit;
    private final AuthSession session;

    public PhotoService(DataSource dataSource, Path dataDir, AuditService audit, AuthSession session) {
        this.dataSource = dataSource;
        this.dataDir = dataDir;
        this.audit = audit;
        this.session = session;
    }

    public Photo add(String entity, long entityId, Path source, String caption) {
        requireUpdate(entity);
        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("Файл не найден");
        }
        String mime;
        try {
            mime = detect(source);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось прочитать файл", e);
        }
        if (mime == null) {
            throw new IllegalArgumentException("Поддерживаются только JPG, PNG и WebP");
        }
        try {
            long size = Files.size(source);
            if (size <= 0 || size > MAX_SIZE) {
                throw new IllegalArgumentException("Размер файла должен быть не больше 10 МБ");
            }
            String uuid = UUID.randomUUID().toString();
            String extension = switch (mime) {
                case "image/jpeg" -> "jpg";
                case "image/png" -> "png";
                default -> "webp";
            };
            Path targetDir = safeDirectory(entity);
            Path target = targetDir.resolve(uuid + "." + extension).normalize();
            if (!target.startsWith(targetDir)) {
                throw new IllegalArgumentException("Недопустимый путь");
            }
            Files.createDirectories(targetDir);
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            int[] imageSize = imageSize(target);
            Path thumb = thumbnail(target, entity, uuid);
            String sha = sha256(target);
            boolean cover = !hasCover(entity, entityId);
            String sql = "INSERT INTO entity_photo (sync_uuid, entity, entity_id, file_path, "
                    + "original_name, mime, size_bytes, width, height, sha256, caption, is_cover, "
                    + "sort_order, created_at, created_by, row_version) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, 1)";
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement statement = connection.prepareStatement(sql,
                         Statement.RETURN_GENERATED_KEYS)) {
                statement.setString(1, uuid);
                statement.setString(2, entity);
                statement.setLong(3, entityId);
                statement.setString(4, target.toString());
                statement.setString(5, source.getFileName().toString());
                statement.setString(6, mime);
                statement.setLong(7, size);
                statement.setInt(8, imageSize[0]);
                statement.setInt(9, imageSize[1]);
                statement.setString(10, sha);
                statement.setString(11, caption);
                statement.setBoolean(12, cover);
                statement.setString(13, Instant.now().toString());
                if (session == null) {
                    statement.setNull(14, java.sql.Types.INTEGER);
                } else {
                    statement.setInt(14, session.userId());
                }
                statement.executeUpdate();
                long id;
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    keys.next();
                    id = keys.getLong(1);
                }
                Photo photo = new Photo(id, entity, entityId, target.toString(), thumb.toString(), mime,
                        size, imageSize[0], imageSize[1], caption, cover, 0);
                connection.close();
                audit.record(session == null ? null : session.userId(), "photo.added", entity,
                        String.valueOf(entityId), null, "{\"photo_id\":" + id + "}");
                return photo;
            }
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось сохранить фото: " + e.getMessage(), e);
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось записать метаданные фото", e);
        }
    }

    public List<Photo> list(String entity, long entityId) {
        String sql = "SELECT photo_id, entity, entity_id, file_path, mime, size_bytes, width, height, "
                + "caption, is_cover, sort_order FROM entity_photo "
                + "WHERE entity = ? AND entity_id = ? ORDER BY is_cover DESC, sort_order, photo_id";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, entity);
            statement.setLong(2, entityId);
            try (ResultSet rs = statement.executeQuery()) {
                List<Photo> result = new ArrayList<>();
                while (rs.next()) {
                    Path file = Path.of(rs.getString(4));
                    Path thumb = thumbnailPath(entity, file);
                    if (!Files.isRegularFile(thumb)) {
                        thumb = file;
                    }
                    result.add(new Photo(rs.getLong(1), rs.getString(2), rs.getLong(3),
                            file.toString(), thumb.toString(), rs.getString(5),
                            rs.getLong(6), rs.getInt(7), rs.getInt(8), rs.getString(9),
                            rs.getBoolean(10), rs.getInt(11)));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать фотографии", e);
        }
    }

    /** Обложки всех сущностей одного типа: entity_id -> путь к превью. */
    public Map<Long, String> coverThumbs(String entity) {
        String sql = "SELECT entity_id, file_path FROM entity_photo "
                + "WHERE entity = ? AND is_cover = 1";
        Map<Long, String> result = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, entity);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    Path file = Path.of(rs.getString(2));
                    Path thumb = thumbnailPath(entity, file);
                    result.put(rs.getLong(1),
                            (Files.isRegularFile(thumb) ? thumb : file).toString());
                }
            }
            return result;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать обложки", e);
        }
    }

    public void delete(long photoId) {
        String select = "SELECT entity, entity_id, file_path FROM entity_photo WHERE photo_id = ?";
        boolean[] deleted = {false};
        String[] deletedEntity = {null};
        long[] deletedEntityId = {0};
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String entity = null;
                long entityId = 0;
                Path file = null;
                try (PreparedStatement statement = connection.prepareStatement(select)) {
                    statement.setLong(1, photoId);
                    try (ResultSet rs = statement.executeQuery()) {
                        if (rs.next()) {
                            entity = rs.getString(1);
                            entityId = rs.getLong(2);
                            file = Path.of(rs.getString(3));
                        }
                    }
                }
                if (file == null) {
                    connection.rollback();
                    return;
                }
                requireUpdate(entity);
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM entity_photo WHERE photo_id = ?")) {
                    statement.setLong(1, photoId);
                    statement.executeUpdate();
                }
                connection.commit();
                Files.deleteIfExists(file);
                Path thumb = thumbnailPath(entity, file);
                Files.deleteIfExists(thumb);
                deleted[0] = true;
                deletedEntity[0] = entity;
                deletedEntityId[0] = entityId;
            } catch (SQLException | IOException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("Не удалось удалить фото: " + e.getMessage(), e);
        }
        if (deleted[0]) {
            audit.record(session == null ? null : session.userId(), "photo.deleted", deletedEntity[0],
                    String.valueOf(deletedEntityId[0]), "{\"photo_id\":" + photoId + "}", null);
        }
    }

    public void setCover(long photoId) {
        String select = "SELECT entity, entity_id FROM entity_photo WHERE photo_id = ?";
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String entity;
                long entityId;
                try (PreparedStatement statement = connection.prepareStatement(select)) {
                    statement.setLong(1, photoId);
                    try (ResultSet rs = statement.executeQuery()) {
                        if (!rs.next()) {
                            connection.rollback();
                            return;
                        }
                        entity = rs.getString(1);
                        entityId = rs.getLong(2);
                    }
                }
                requireUpdate(entity);
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE entity_photo SET is_cover = 0 WHERE entity = ? AND entity_id = ?")) {
                    statement.setString(1, entity);
                    statement.setLong(2, entityId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE entity_photo SET is_cover = 1, row_version = row_version + 1 WHERE photo_id = ?")) {
                    statement.setLong(1, photoId);
                    statement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось назначить обложку", e);
        }
    }

    private void requireUpdate(String entity) {
        if (session != null && !session.can("entity." + entity + ".update")) {
            throw new SecurityException("Нет права изменять фотографии");
        }
    }

    private Path safeDirectory(String entity) {
        if (!List.of("monument", "artifact", "excavation").contains(entity)) {
            throw new IllegalArgumentException("Неизвестная сущность");
        }
        Path media = dataDir.resolve("media").resolve(entity).normalize();
        if (!media.startsWith(dataDir.resolve("media"))) {
            throw new IllegalArgumentException("Недопустимый путь");
        }
        return media;
    }

    private Path thumbnailPath(String entity, Path original) {
        String name = original.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot < 0 ? name : name.substring(0, dot);
        return dataDir.resolve("media").resolve("thumbs").resolve(entity)
                .resolve(base + ".png");
    }

    private Path thumbnail(Path original, String entity, String uuid) throws IOException {
        Path target = dataDir.resolve("media").resolve("thumbs").resolve(entity)
                .resolve(uuid + ".png");
        Files.createDirectories(target.getParent());
        BufferedImage image = ImageIO.read(original.toFile());
        if (image == null) {
            return target;
        }
        int max = 600;
        double factor = Math.min(1, max / (double) Math.max(image.getWidth(), image.getHeight()));
        int width = Math.max(1, (int) (image.getWidth() * factor));
        int height = Math.max(1, (int) (image.getHeight() * factor));
        BufferedImage thumb = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = thumb.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(image, 0, 0, width, height, null);
        graphics.dispose();
        ImageIO.write(thumb, "png", target.toFile());
        return target;
    }

    private int[] imageSize(Path file) {
        try {
            BufferedImage image = ImageIO.read(file.toFile());
            return image == null ? new int[]{0, 0} : new int[]{image.getWidth(), image.getHeight()};
        } catch (IOException e) {
            return new int[]{0, 0};
        }
    }

    private boolean hasCover(String entity, long entityId) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM entity_photo WHERE entity = ? AND entity_id = ? AND is_cover = 1")) {
            statement.setString(1, entity);
            statement.setLong(2, entityId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            return false;
        }
    }

    private static String detect(Path file) throws IOException {
        byte[] head = new byte[12];
        try (InputStream in = Files.newInputStream(file)) {
            int read = in.read(head);
            if (read < 4) {
                return null;
            }
        }
        if ((head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if ((head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') {
            return "image/png";
        }
        if (head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        }
    }

    public record Photo(long id, String entity, long entityId, String filePath, String thumbPath,
                        String mime, long sizeBytes, int width, int height, String caption,
                        boolean cover, int sortOrder) {
    }
}
