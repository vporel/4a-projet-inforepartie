package com.inforepartie.projet.service;

import com.inforepartie.projet.config.StorageProperties;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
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

    /**
     * Nombre maximal de pixels (largeur x hauteur), ex : 6000 x 4000 = 24 Mpx.
     * Une image décodée occupe environ 4 octets par pixel en mémoire :
     * 25 Mpx = 100 Mo, à comparer aux 768 Mo du conteneur app.
     */
    static final long MAX_PIXELS = 25_000_000L;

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
        String contentType = detectContentType(file);
        checkDimensions(file);
        String storageFilename = UUID.randomUUID() + "." + ALLOWED_TYPES.get(contentType);
        Path target = resolveInside(storageFilename);

        try (InputStream in = file.getInputStream()) {
            long size = Files.copy(in, target); // sans REPLACE_EXISTING : n'écrase jamais un fichier
            return new StoredFile(storageFilename, contentType, size);
        } catch (FileAlreadyExistsException e) {
            throw new StorageException("Échec de l'enregistrement, veuillez réessayer.", e);
        } catch (IOException e) {
            throw new StorageException("Échec de l'enregistrement du fichier.", e);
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
