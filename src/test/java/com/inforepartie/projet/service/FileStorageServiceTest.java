package com.inforepartie.projet.service;

import com.inforepartie.projet.config.StorageProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.zip.CRC32;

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
                .hasMessageContaining("Format not allowed");
        assertThat(tempDir).isEmptyDirectory();      // rien n'a été écrit
    }

    @Test
    void rejectsSvgEvenRenamedAsPng() {
        String svg = "<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\">"
                + "<script>alert(1)</script></svg>";

        assertThatThrownBy(() -> storage.store(upload("image.png", svg.getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(StorageException.class)
                .hasMessageContaining("Format not allowed");
    }

    @Test
    void rejectsEmptyFile() {
        assertThatThrownBy(() -> storage.store(upload("vide.jpg", new byte[0])))
                .isInstanceOf(StorageException.class)
                .hasMessage("No file selected.");
    }

    @Test
    void rejectsFileOver10Mb() {
        byte[] tooBig = new byte[(int) FileStorageService.MAX_FILE_SIZE + 1]; // 10 Mo + 1 octet

        assertThatThrownBy(() -> storage.store(upload("grosse.jpg", tooBig)))
                .isInstanceOf(StorageException.class)
                .hasMessage("File too large: 10 MB maximum.");
        assertThat(tempDir).isEmptyDirectory();
    }

    @Test
    void ignoresPathInOriginalFilename() throws IOException {
        StoredFile stored = storage.store(upload("../../etc/evil.png", image("png")));

        // L'image et sa miniature sont bien DANS le dossier de stockage, sous des noms UUID
        try (var files = Files.list(tempDir)) {      // flux fermé automatiquement
            assertThat(files).containsExactlyInAnyOrder(
                    tempDir.resolve(stored.storageFilename()),
                    tempDir.resolve(stored.thumbnailFilename()));
        }
    }

    @Test
    void createsThumbnail300pxWideKeepingProportions() throws IOException {
        StoredFile stored = storage.store(upload("paysage.png", image("png", 1200, 800)));

        assertThat(stored.thumbnailFilename())
                .matches("[0-9a-f-]{36}\\.jpg")
                .isNotEqualTo(stored.storageFilename());
        BufferedImage thumb = ImageIO.read(tempDir.resolve(stored.thumbnailFilename()).toFile());
        assertThat(thumb.getWidth()).isEqualTo(300);
        assertThat(thumb.getHeight()).isEqualTo(200);   // 1200x800 -> 300x200
    }

    @Test
    void doesNotEnlargeSmallImages() throws IOException {
        StoredFile stored = storage.store(upload("petit.webp", TINY_WEBP)); // 1x1 pixel

        BufferedImage thumb = ImageIO.read(tempDir.resolve(stored.thumbnailFilename()).toFile());
        assertThat(thumb.getWidth()).isEqualTo(1);
    }

    @Test
    void rejectsPixelBomb() {
        // Quelques dizaines d'octets, mais l'en-tête annonce 30 000 x 30 000 = 900 Mpx
        byte[] bomb = pngHeader(30_000, 30_000);

        assertThatThrownBy(() -> storage.store(upload("bombe.png", bomb)))
                .isInstanceOf(StorageException.class)
                .hasMessageContaining("too large");
        assertThat(tempDir).isEmptyDirectory();
    }

    @Test
    void rejectsCorruptedImage() {
        // Commence comme un PNG (Tika dit image/png) mais la suite est illisible
        byte[] corrupted = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

        assertThatThrownBy(() -> storage.store(upload("casse.png", corrupted)))
                .isInstanceOf(StorageException.class)
                .hasMessage("Unreadable image.");
    }

    @Test
    void loadsStoredFile() throws IOException {
        byte[] png = image("png");
        StoredFile stored = storage.store(upload("a.png", png));

        Resource resource = storage.load(stored.storageFilename());

        assertThat(resource.getContentAsByteArray()).isEqualTo(png);   // mêmes octets
    }

    @Test
    void loadRejectsUnknownFileAndPathTraversal() {
        assertThatThrownBy(() -> storage.load("inconnu.jpg"))
                .isInstanceOf(StoredFileNotFoundException.class);
        assertThatThrownBy(() -> storage.load("../../etc/passwd"))
                .isInstanceOf(StorageException.class);
    }

    @Test
    void deletesImageAndThumbnail() throws IOException {
        StoredFile stored = storage.store(upload("a.png", image("png")));

        assertThat(storage.delete(stored.storageFilename())).isTrue();
        assertThat(storage.delete(stored.thumbnailFilename())).isTrue();
        assertThat(tempDir).isEmptyDirectory();
    }

    @Test
    void deleteOfMissingOrNullFileReturnsFalse() {
        assertThat(storage.delete("inconnu.jpg")).isFalse();
        assertThat(storage.delete(null)).isFalse();
    }

    // ------------------------------------------------------------------ outils

    /** Début de fichier PNG (signature + bloc IHDR) annonçant les dimensions voulues. */
    private static byte[] pngHeader(int width, int height) {
        ByteBuffer ihdr = ByteBuffer.allocate(17)
                .put("IHDR".getBytes(StandardCharsets.US_ASCII))
                .putInt(width).putInt(height)
                .put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0); // 8 bits, RGB
        CRC32 crc = new CRC32();
        crc.update(ihdr.array());
        return ByteBuffer.allocate(8 + 4 + 17 + 4)
                .put(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})
                .putInt(13).put(ihdr.array()).putInt((int) crc.getValue())
                .array();
    }

    /** Fichier envoyé avec un Content-Type mensonger : le service doit l'ignorer. */
    @Test
    void thumbnailOfSidewaysPhoneJpegIsTurnedUpright() throws IOException {
        // Comme un téléphone tenu debout : pixels enregistrés en 600x400, EXIF Orientation = 6
        byte[] jpeg = withExifOrientation(image("jpg", 600, 400), 6);

        StoredFile stored = storage.store(upload("IMG_1234.JPG", jpeg));

        BufferedImage thumb = ImageIO.read(tempDir.resolve(stored.thumbnailFilename()).toFile());
        assertThat(thumb.getWidth()).isEqualTo(300);
        assertThat(thumb.getHeight()).isEqualTo(450); // affichée 400x600 (portrait) -> 300x450
        assertThat(Files.readAllBytes(tempDir.resolve(stored.storageFilename()))).isEqualTo(jpeg); // original intact
    }

    @Test
    void readsOrientationAndDefaultsTo1() throws IOException {
        Path rotated = tempDir.resolve("rotated.jpg");
        Files.write(rotated, withExifOrientation(image("jpg", 20, 10), 8));
        Path plain = tempDir.resolve("plain.png");
        Files.write(plain, image("png"));

        assertThat(FileStorageService.readOrientation(rotated)).isEqualTo(8);
        assertThat(FileStorageService.readOrientation(plain)).isEqualTo(1); // pas d'EXIF
    }

    /**
     * Les 8 orientations EXIF : on suit le coin rouge (en haut à gauche dans le fichier)
     * et on vérifie où il se retrouve une fois l'image remise droite.
     */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "1, 3, 2, top-left",
            "2, 3, 2, top-right",
            "3, 3, 2, bottom-right",
            "4, 3, 2, bottom-left",
            "5, 2, 3, top-left",
            "6, 2, 3, top-right",
            "7, 2, 3, bottom-right",
            "8, 2, 3, bottom-left"
    })
    void applyOrientationPutsEachCornerInPlace(int orientation, int width, int height, String redCorner) {
        BufferedImage stored = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB); // noire, 3 de large
        stored.setRGB(0, 0, 0xFF0000);                                              // coin rouge

        BufferedImage upright = FileStorageService.applyOrientation(stored, orientation);

        assertThat(upright.getWidth()).isEqualTo(width);
        assertThat(upright.getHeight()).isEqualTo(height);
        int x = redCorner.endsWith("left") ? 0 : width - 1;
        int y = redCorner.startsWith("top") ? 0 : height - 1;
        assertThat(upright.getRGB(x, y) & 0xFFFFFF).isEqualTo(0xFF0000);
    }

    /**
     * Ajoute à un JPEG un bloc EXIF minimal (APP1) contenant seulement l'étiquette Orientation,
     * comme le font les appareils photo. Structure : "Exif" + en-tête TIFF + 1 entrée (0x0112).
     */
    private static byte[] withExifOrientation(byte[] jpeg, int orientation) {
        byte[] tiff = {
                'M', 'M', 0, 42, 0, 0, 0, 8,        // en-tête TIFF (gros-boutiste), 1er répertoire à l'octet 8
                0, 1,                               // 1 entrée
                0x01, 0x12, 0, 3, 0, 0, 0, 1,       // étiquette 0x0112 (Orientation), type SHORT, 1 valeur
                0, (byte) orientation, 0, 0,        // la valeur
                0, 0, 0, 0                          // pas de répertoire suivant
        };
        byte[] exifHeader = {'E', 'x', 'i', 'f', 0, 0};
        int length = 2 + exifHeader.length + tiff.length; // la longueur du segment se compte elle-même
        ByteBuffer out = ByteBuffer.allocate(jpeg.length + 2 + length);
        out.put(jpeg, 0, 2);                                 // SOI (FF D8)
        out.put((byte) 0xFF).put((byte) 0xE1).putShort((short) length).put(exifHeader).put(tiff);
        out.put(jpeg, 2, jpeg.length - 2);                   // reste du JPEG d'origine
        return out.array();
    }

    private static MockMultipartFile upload(String originalName, byte[] content) {
        return new MockMultipartFile("file", originalName, "image/jpeg", content);
    }

    /** Vraie image 10x10 générée en mémoire (png, jpg ou gif). */
    private static byte[] image(String format) throws IOException {
        return image(format, 10, 10);
    }

    /** Vraie image de la taille voulue, générée en mémoire. */
    private static byte[] image(String format, int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    /** Java ne sait pas écrire du WebP : on utilise une image 1x1 WebP toute faite. */
    private static final byte[] TINY_WEBP =
            Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");
}
