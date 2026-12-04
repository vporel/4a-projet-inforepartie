package com.inforepartie.projet.service;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.MetadataException;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.inforepartie.projet.config.StorageProperties;
import org.apache.tika.Tika;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Stockage des fichiers photo sur le disque (jamais en base).
 * Tous les contrôles de sécurité sur les fichiers sont réunis ici.
 */
@Service
public class FileStorageService {

    /**
     * Types acceptés (détectés par le contenu) et extension utilisée pour le stockage.
     * Le SVG n'y est pas : c'est du XML qui peut contenir du JavaScript.
     */
    private static final Map<String, String> ALLOWED_TYPES = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/gif", "gif",
            "image/webp", "webp");

    /** Taille maximale d'une photo : 10 Mo (la limite Tomcat est un peu plus haute, voir application.properties). */
    public static final long MAX_FILE_SIZE = 10L * 1024 * 1024;

    /**
     * Nombre maximal de pixels (largeur x hauteur), ex : 6000 x 4000 = 24 Mpx.
     * Une image décodée occupe environ 4 octets par pixel en mémoire :
     * 25 Mpx = 100 Mo, à comparer aux 768 Mo du conteneur app.
     */
    static final long MAX_PIXELS = 25_000_000L;

    /** Largeur des miniatures affichées dans la grille de photos. */
    static final int THUMBNAIL_WIDTH = 300;

    /** Détecteur de type par les premiers octets (sans regarder le nom du fichier). */
    private final Tika tika = new Tika();

    /** Dossier de stockage, en chemin absolu et normalisé (sans « .. »). */
    private final Path root;

    public FileStorageService(StorageProperties properties) {
        this.root = Path.of(properties.location()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root); // ne fait rien si le dossier existe déjà
        } catch (IOException e) {
            throw new StorageException("Cannot create the storage folder.", e);
        }
        // Enregistre les lecteurs d'images ajoutés par des bibliothèques (WebP de TwelveMonkeys).
        // Utile dans le jar Spring Boot, où ImageIO ne les trouve pas toujours tout seul.
        ImageIO.scanForPlugins();
    }

    /**
     * Enregistre une photo envoyée sur le disque.
     * Le fichier est nommé UUID + extension déduite du type détecté :
     * le nom d'origine n'est jamais utilisé dans un chemin.
     */
    public StoredFile store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new StorageException("No file selected.");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new StorageException("File too large: 10 MB maximum.");
        }
        String contentType = detectContentType(file);
        checkDimensions(file);
        String storageFilename = UUID.randomUUID() + "." + ALLOWED_TYPES.get(contentType);
        Path target = resolveInside(storageFilename);

        long size;
        try (InputStream in = file.getInputStream()) {
            size = Files.copy(in, target); // sans REPLACE_EXISTING : n'écrase jamais un fichier
        } catch (FileAlreadyExistsException e) {
            throw new StorageException("Could not save the file, please try again.", e);
        } catch (IOException e) {
            throw new StorageException("Could not save the file.", e);
        }

        try {
            String thumbnailFilename = createThumbnail(target);
            return new StoredFile(storageFilename, thumbnailFilename, contentType, size);
        } catch (RuntimeException e) {
            // Pas de miniature = envoi raté : on ne laisse pas l'original orphelin sur le disque
            deleteQuietly(target);
            throw e;
        }
    }

    /**
     * Charge un fichier enregistré pour l'envoyer au navigateur.
     * Attention : aucun contrôle de droits ici, il doit être fait AVANT par le SecurityService.
     *
     * @param filename nom stocké en base (storage_filename ou thumbnail_filename)
     */
    public Resource load(String filename) {
        Path file = resolveInside(filename);
        if (!Files.isRegularFile(file)) {
            throw new StoredFileNotFoundException(filename);
        }
        return new FileSystemResource(file);
    }

    /**
     * Supprime un fichier enregistré (image ou miniature).
     * ON DELETE CASCADE supprime les lignes en base, pas les fichiers : c'est à nous de le faire.
     *
     * @param filename nom stocké en base, peut être null (photo sans miniature)
     * @return true si un fichier a été supprimé, false s'il n'existait pas
     */
    public boolean delete(String filename) {
        if (filename == null) {
            return false;
        }
        try {
            return Files.deleteIfExists(resolveInside(filename));
        } catch (IOException e) {
            throw new StorageException("Could not delete the file.", e);
        }
    }

    /**
     * Détecte le type réel du fichier à partir de son contenu.
     * On ignore volontairement l'extension et le Content-Type envoyés par le navigateur :
     * le client peut les falsifier librement.
     *
     * @return le type MIME détecté, s'il fait partie des types acceptés
     */
    private String detectContentType(MultipartFile file) {
        String detected;
        try (InputStream in = file.getInputStream()) {
            detected = tika.detect(in);
        } catch (IOException e) {
            throw new StorageException("Cannot read the uploaded file.", e);
        }
        if (!ALLOWED_TYPES.containsKey(detected)) {
            throw new StorageException("Format not allowed: only JPEG, PNG, GIF and WebP are accepted.");
        }
        return detected;
    }

    /**
     * Refuse les images trop grandes en pixels, AVANT de les décoder.
     * Un fichier léger (quelques Ko) peut annoncer 30 000 x 30 000 pixels
     * (« bombe de décompression ») : le décoder saturerait la mémoire de la JVM.
     * On lit donc seulement l'en-tête de l'image, qui contient ses dimensions.
     */
    private void checkDimensions(MultipartFile file) {
        try (InputStream in = file.getInputStream();
             ImageInputStream iis = new MemoryCacheImageInputStream(in)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new StorageException("Unreadable image.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0); // lit l'en-tête seulement
                if (pixels > MAX_PIXELS) {
                    throw new StorageException("Image too large: 25 million pixels maximum.");
                }
            } finally {
                reader.dispose(); // libère les ressources du lecteur
            }
        } catch (IOException e) {
            throw new StorageException("Unreadable image.", e);
        }
    }

    /**
     * Crée la miniature d'une image déjà enregistrée (et dont la taille a été vérifiée).
     * Largeur THUMBNAIL_WIDTH, proportions conservées, toujours en JPEG, sous son propre UUID.
     *
     * @return le nom du fichier miniature
     */
    private String createThumbnail(Path original) {
        BufferedImage image;
        try {
            image = ImageIO.read(original.toFile()); // décode l'image (sans danger après checkDimensions)
        } catch (IOException e) {
            throw new StorageException("Unreadable image.", e);
        }
        if (image == null) {
            throw new StorageException("Unreadable image.");
        }

        // Les téléphones enregistrent les pixels toujours dans le même sens et ajoutent une étiquette EXIF
        // « Orientation » (ex. 6 = tourner de 90° pour l'afficher). Le navigateur l'applique à l'original,
        // mais ImageIO l'ignore : sans ce traitement, la miniature serait couchée.
        int orientation = readOrientation(original);
        boolean sideways = orientation >= 5; // 5 à 8 : un quart de tour, largeur et hauteur s'échangent
        int shownWidth = sideways ? image.getHeight() : image.getWidth();
        int shownHeight = sideways ? image.getWidth() : image.getHeight();

        // Taille de la miniature TELLE QU'AFFICHÉE ; une petite image n'est pas agrandie
        int width = Math.min(THUMBNAIL_WIDTH, shownWidth);
        int height = Math.max(1, Math.round((float) shownHeight * width / shownWidth));

        // On réduit d'abord (dans le sens d'origine), puis on tourne la petite image : beaucoup moins de calcul.
        // TYPE_INT_RGB : pas de transparence, car le JPEG ne la gère pas
        int scaledWidth = sideways ? height : width;
        int scaledHeight = sideways ? width : height;
        BufferedImage scaled = new BufferedImage(scaledWidth, scaledHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, scaledWidth, scaledHeight);                  // fond blanc sous les zones transparentes
            g.drawImage(image, 0, 0, scaledWidth, scaledHeight, null);    // redimensionne en dessinant
        } finally {
            g.dispose();
        }
        BufferedImage thumbnail = applyOrientation(scaled, orientation);

        String thumbnailFilename = UUID.randomUUID() + ".jpg";
        Path target = resolveInside(thumbnailFilename);
        try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
            ImageIO.write(thumbnail, "jpg", out);
        } catch (IOException e) {
            deleteQuietly(target);
            throw new StorageException("Could not create the thumbnail.", e);
        }
        return thumbnailFilename;
    }

    /**
     * Valeur EXIF « Orientation » (1 à 8) de l'image, ou 1 (= image déjà droite) si elle n'en a pas
     * ou si les métadonnées sont illisibles : une étiquette abîmée ne doit pas faire échouer l'envoi.
     */
    static int readOrientation(Path image) {
        try {
            ExifIFD0Directory exif = ImageMetadataReader.readMetadata(image.toFile())
                    .getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (exif != null && exif.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                int orientation = exif.getInt(ExifIFD0Directory.TAG_ORIENTATION);
                return orientation >= 1 && orientation <= 8 ? orientation : 1;
            }
        } catch (ImageProcessingException | IOException | MetadataException e) {
            // pas d'EXIF exploitable : on garde l'image telle quelle
        }
        return 1;
    }

    /**
     * Remet l'image dans le sens d'affichage indiqué par l'orientation EXIF.
     * Chaque pixel (x, y) de l'image enregistrée (largeur w, hauteur h) va à sa place affichée :
     * 2 = miroir, 3 = demi-tour, 4 = miroir vertical, 5 = transposée,
     * 6 = quart de tour à droite, 7 = transverse, 8 = quart de tour à gauche.
     * Fait pixel par pixel : simple à vérifier, et rapide sur une miniature de 300 pixels de large.
     */
    static BufferedImage applyOrientation(BufferedImage image, int orientation) {
        if (orientation <= 1 || orientation > 8) {
            return image;
        }
        int w = image.getWidth();
        int h = image.getHeight();
        boolean sideways = orientation >= 5;
        BufferedImage result = new BufferedImage(sideways ? h : w, sideways ? w : h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = image.getRGB(x, y);
                switch (orientation) {
                    case 2 -> result.setRGB(w - 1 - x, y, rgb);
                    case 3 -> result.setRGB(w - 1 - x, h - 1 - y, rgb);
                    case 4 -> result.setRGB(x, h - 1 - y, rgb);
                    case 5 -> result.setRGB(y, x, rgb);
                    case 6 -> result.setRGB(h - 1 - y, x, rgb);
                    case 7 -> result.setRGB(h - 1 - y, w - 1 - x, rgb);
                    default -> result.setRGB(y, w - 1 - x, rgb); // 8
                }
            }
        }
        return result;
    }

    /** Supprime un fichier sans lever d'erreur (utilisé pour nettoyer après un échec). */
    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // rien de plus à faire : l'erreur d'origine est déjà remontée
        }
    }

    /**
     * Construit le chemin d'un fichier dans le dossier de stockage
     * et refuse tout chemin qui en sortirait (protection contre « ../ »).
     */
    private Path resolveInside(String filename) {
        try {
            Path path = root.resolve(filename).normalize();
            // Le chemin doit être dans root, et pas root lui-même
            if (!path.startsWith(root) || path.equals(root)) {
                throw new StorageException("Invalid file name.");
            }
            return path;
        } catch (InvalidPathException e) {
            // Caractères interdits par le système de fichiers (ex : caractère nul)
            throw new StorageException("Invalid file name.");
        }
    }
}
