package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.Utilisateur;
import com.inforepartie.projet.dto.PhotoUploadForm;
import com.inforepartie.projet.repository.PhotoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/** Règles métier des photos : relie le stockage des fichiers (disque) et la base. */
@Service
public class PhotoService {

    /** Taille de la colonne original_filename (VARCHAR(255)). */
    private static final int MAX_FILENAME_LENGTH = 255;

    private final PhotoRepository photoRepository;
    private final FileStorageService storage;

    public PhotoService(PhotoRepository photoRepository, FileStorageService storage) {
        this.photoRepository = photoRepository;
        this.storage = storage;
    }

    /**
     * Enregistre une nouvelle photo : le fichier sur le disque, puis ses informations en base.
     * Le formulaire doit déjà avoir été validé (@Valid) par le contrôleur.
     *
     * @param owner utilisateur connecté, propriétaire de la photo
     */
    @Transactional
    public Photo upload(PhotoUploadForm form, Utilisateur owner) {
        Objects.requireNonNull(owner, "owner"); // vérifié avant d'écrire quoi que ce soit sur le disque

        StoredFile stored = storage.store(form.getFile()); // contrôles de sécurité du fichier
        try {
            Photo photo = new Photo();
            photo.setTitle(form.getTitle().strip());
            photo.setDescription(blankToNull(form.getDescription()));
            photo.setVisibility(form.getVisibility());
            photo.setOriginalFilename(displayName(form.getFile().getOriginalFilename()));
            photo.setStorageFilename(stored.storageFilename());
            photo.setThumbnailFilename(stored.thumbnailFilename());
            photo.setContentType(stored.contentType());
            photo.setSizeBytes(stored.sizeBytes());
            photo.setOwner(owner);
            // saveAndFlush : l'INSERT part tout de suite, une erreur SQL arrive donc ICI, dans le try
            return photoRepository.saveAndFlush(photo);
        } catch (RuntimeException e) {
            // La base a refusé : on supprime les fichiers déjà écrits pour ne pas laisser d'orphelins
            deleteQuietly(stored.storageFilename(), e);
            deleteQuietly(stored.thumbnailFilename(), e);
            throw e;
        }
    }

    /**
     * Nom d'origine, gardé pour l'affichage uniquement (jamais comme chemin).
     * Certains navigateurs envoient le chemin complet (C:\Users\...\photo.jpg) : on garde la fin.
     */
    private static String displayName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return null;
        }
        String name = originalFilename.substring(
                Math.max(originalFilename.lastIndexOf('/'), originalFilename.lastIndexOf('\\')) + 1);
        return name.length() > MAX_FILENAME_LENGTH ? name.substring(0, MAX_FILENAME_LENGTH) : name;
    }

    /** Description vide ou faite d'espaces : on enregistre NULL plutôt que "". */
    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /** Nettoyage après échec : une erreur ici ne doit pas cacher l'erreur d'origine. */
    private void deleteQuietly(String filename, RuntimeException original) {
        try {
            storage.delete(filename);
        } catch (RuntimeException e) {
            original.addSuppressed(e); // reste visible dans les logs, attachée à l'erreur d'origine
        }
    }
}
