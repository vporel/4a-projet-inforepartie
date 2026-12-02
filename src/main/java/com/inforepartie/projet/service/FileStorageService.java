package com.inforepartie.projet.service;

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
    static final long MAX_FILE_SIZE = 10L * 1024 * 1024;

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
            throw new StorageException("Impossible de créer le dossier de stockage.", e);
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
            throw new StorageException("Aucun fichier sélectionné.");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new StorageException("Fichier trop volumineux : 10 Mo maximum.");
        }
        String contentType = detectContentType(file);
        checkDimensions(file);
        String storageFilename = UUID.randomUUID() + "." + ALLOWED_TYPES.get(contentType);
        Path target = resolveInside(storageFilename);

        long size;
        try (InputStream in = file.getInputStream()) {
            size = Files.copy(in, target); // sans REPLACE_EXISTING : n'écrase jamais un fichier
        } catch (FileAlreadyExistsException e) {
            throw new StorageException("Échec de l'enregistrement, veuillez réessayer.", e);
        } catch (IOException e) {
            throw new StorageException("Échec de l'enregistrement du fichier.", e);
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
            throw new StorageException("Échec de la suppression du fichier.", e);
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
            throw new StorageException("Impossible de lire le fichier envoyé.", e);
        }
        if (!ALLOWED_TYPES.containsKey(detected)) {
            throw new StorageException("Format refusé : seuls JPEG, PNG, GIF et WebP sont acceptés.");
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
                throw new StorageException("Image illisible.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0); // lit l'en-tête seulement
                if (pixels > MAX_PIXELS) {
                    throw new StorageException("Image trop grande : 25 millions de pixels maximum.");
                }
            } finally {
                reader.dispose(); // libère les ressources du lecteur
            }
        } catch (IOException e) {
            throw new StorageException("Image illisible.", e);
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
            throw new StorageException("Image illisible.", e);
        }
        if (image == null) {
            throw new StorageException("Image illisible.");
        }

        // Petite image : on ne l'agrandit pas
        int width = Math.min(THUMBNAIL_WIDTH, image.getWidth());
        int height = Math.max(1, Math.round((float) image.getHeight() * width / image.getWidth()));

        // TYPE_INT_RGB : pas de transparence, car le JPEG ne la gère pas
        BufferedImage thumbnail = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = thumbnail.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);                  // fond blanc sous les zones transparentes
            g.drawImage(image, 0, 0, width, height, null);    // redimensionne en dessinant
        } finally {
            g.dispose();
        }

        String thumbnailFilename = UUID.randomUUID() + ".jpg";
        Path target = resolveInside(thumbnailFilename);
        try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
            ImageIO.write(thumbnail, "jpg", out);
        } catch (IOException e) {
            deleteQuietly(target);
            throw new StorageException("Échec de la création de la miniature.", e);
        }
        return thumbnailFilename;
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
                throw new StorageException("Nom de fichier invalide.");
            }
            return path;
        } catch (InvalidPathException e) {
            // Caractères interdits par le système de fichiers (ex : caractère nul)
            throw new StorageException("Nom de fichier invalide.");
        }
    }
}
