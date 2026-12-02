package com.inforepartie.projet.service;

import com.inforepartie.projet.config.StorageProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Stockage des fichiers photo sur le disque (jamais en base).
 * Tous les contrôles de sécurité sur les fichiers sont réunis ici.
 */
@Service
public class FileStorageService {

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
