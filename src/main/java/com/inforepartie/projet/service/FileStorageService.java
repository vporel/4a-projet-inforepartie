package com.inforepartie.projet.service;

import com.inforepartie.projet.config.StorageProperties;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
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
