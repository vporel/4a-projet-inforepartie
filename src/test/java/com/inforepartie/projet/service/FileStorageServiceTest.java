package com.inforepartie.projet.service;

import com.inforepartie.projet.config.StorageProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests unitaires de FileStorageService : aucun Spring, juste la classe et un dossier temporaire. */
class FileStorageServiceTest {

    /** Dossier vide créé par JUnit avant chaque test, supprimé après. */
    @TempDir
    Path tempDir;

    private FileStorageService storage;

    @BeforeEach
    void setUp() {
        storage = new FileStorageService(new StorageProperties(tempDir.toString()));
    }

    @Test
    void storesRealPngUnderUuidName() throws IOException {
        byte[] png = image("png");
        MockMultipartFile file = new MockMultipartFile("file", "vacances.png", "image/png", png);

        StoredFile stored = storage.store(file);

        assertThat(stored.contentType()).isEqualTo("image/png");
        assertThat(stored.sizeBytes()).isEqualTo(png.length);
        assertThat(stored.storageFilename())
                .matches("[0-9a-f-]{36}\\.png")      // UUID + extension
                .doesNotContain("vacances");         // le nom d'origine n'est pas utilisé
        assertThat(tempDir.resolve(stored.storageFilename())).exists();
    }

    @Test
    void storesJpegGifAndWebp() throws IOException {
        assertThat(storage.store(upload("a.jpg", image("jpg"))).contentType()).isEqualTo("image/jpeg");
        assertThat(storage.store(upload("a.gif", image("gif"))).contentType()).isEqualTo("image/gif");
        assertThat(storage.store(upload("a.webp", TINY_WEBP)).contentType()).isEqualTo("image/webp");
    }

    @Test
    void rejectsTextRenamedAsJpg() {
        MockMultipartFile fake = upload("photo.jpg", "je suis du texte".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> storage.store(fake))
                .isInstanceOf(StorageException.class)
                .hasMessageContaining("Format refusé");
        assertThat(tempDir).isEmptyDirectory();      // rien n'a été écrit
    }

    @Test
    void rejectsSvgEvenRenamedAsPng() {
        String svg = "<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\">"
                + "<script>alert(1)</script></svg>";

        assertThatThrownBy(() -> storage.store(upload("image.png", svg.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(StorageException.class)
                .hasMessageContaining("Format refusé");
    }

    @Test
    void rejectsEmptyFile() {
        assertThatThrownBy(() -> storage.store(upload("vide.jpg", new byte[0])))
                .isInstanceOf(StorageException.class)
                .hasMessage("Aucun fichier sélectionné.");
    }

    @Test
    void ignoresPathInOriginalFilename() throws IOException {
        StoredFile stored = storage.store(upload("../../etc/evil.png", image("png")));

        // Le fichier est bien DANS le dossier de stockage, sous un nom UUID
        try (var files = Files.list(tempDir)) {      // flux fermé automatiquement
            assertThat(files).containsExactly(tempDir.resolve(stored.storageFilename()));
        }
    }

    // ------------------------------------------------------------------ outils

    /** Fichier envoyé avec un Content-Type mensonger : le service doit l'ignorer. */
    private static MockMultipartFile upload(String originalName, byte[] content) {
        return new MockMultipartFile("file", originalName, "image/jpeg", content);
    }

    /** Vraie image 10x10 générée en mémoire (png, jpg ou gif). */
    private static byte[] image(String format) throws IOException {
        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    /** Java ne sait pas écrire du WebP : on utilise une image 1x1 WebP toute faite. */
    private static final byte[] TINY_WEBP =
            Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");
}
