package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.security.AuthSession;
import de.archaeo.security.LoginOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoServiceTest {
    @TempDir
    Path tempDir;
    private AppContext context;
    private PhotoService photos;
    private Path png;

    @BeforeEach
    void setUp() throws Exception {
        context = AppContext.create(AppConfig.load(tempDir.resolve("none.properties"),
                Map.of("ARCHAEO_DATA_DIR", tempDir.toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs").toString()),
                System.getProperties()));
        context.initializeDatabase();
        LoginOutcome outcome = context.authService().login("manager", "manager".toCharArray(), false);
        AuthSession session = ((LoginOutcome.Success) outcome).session();
        photos = context.photoService(session);
        png = tempDir.resolve("photo.png");
        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.ORANGE);
        graphics.fillRect(0, 0, 800, 600);
        graphics.dispose();
        ImageIO.write(image, "png", png.toFile());
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void addsPhotoCreatesThumbnailAndFirstIsCover() throws Exception {
        PhotoService.Photo photo = photos.add("monument", 1, png, "Тестовое фото");
        assertThat(photo.cover()).isTrue();
        assertThat(photo.mime()).isEqualTo("image/png");
        assertThat(photo.width()).isEqualTo(800);
        assertThat(Path.of(photo.filePath())).exists();
        assertThat(Path.of(photo.thumbPath())).exists();
        assertThat(photos.list("monument", 1)).hasSize(1);
        assertThat(context.auditService().recent(100))
                .anyMatch(entry -> entry.action().equals("photo.added"));
    }

    @Test
    void onlyOneCoverAndCoverCanBeChanged() {
        PhotoService.Photo first = photos.add("monument", 1, png, "first");
        PhotoService.Photo second = photos.add("monument", 1, png, "second");
        assertThat(second.cover()).isFalse();
        photos.setCover(second.id());
        assertThat(photos.list("monument", 1)).filteredOn(PhotoService.Photo::cover)
                .extracting(PhotoService.Photo::id).containsExactly(second.id());
        assertThat(first.cover()).isTrue();
    }

    @Test
    void rejectsFakeExtensionAndInvalidMagicBytes() throws Exception {
        Path fake = tempDir.resolve("fake.jpg");
        Files.writeString(fake, "not an image");
        assertThatThrownBy(() -> photos.add("monument", 1, fake, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deleteRemovesMetadataAndFiles() {
        PhotoService.Photo photo = photos.add("monument", 1, png, null);
        Path file = Path.of(photo.filePath());
        Path thumb = Path.of(photo.thumbPath());
        photos.delete(photo.id());
        assertThat(photos.list("monument", 1)).isEmpty();
        assertThat(file).doesNotExist();
        assertThat(thumb).doesNotExist();
    }
}
