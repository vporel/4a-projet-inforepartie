package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.web.dto.PhotoUploadForm;
import com.inforepartie.projet.repository.PhotoRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/** Règles métier des photos : relie le stockage des fichiers (disque) et la base. */
@Service
public class PhotoService {

    /** Taille de la colonne original_filename (VARCHAR(255)). */
    private static final int MAX_FILENAME_LENGTH = 255;

    /** Nombre de photos par page de la galerie (multiple de 2, 3 et 4 : grille toujours pleine). */
    static final int PAGE_SIZE = 12;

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
    public Photo upload(PhotoUploadForm form, User owner) {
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
     * Renvoie une photo si l'utilisateur a le droit de la voir.
     * Règle provisoire : le propriétaire, ou tout le monde si la photo est publique.
     * Les partages (table partage) seront ajoutés avec le SecurityService.
     *
     * @throws PhotoNotFoundException si la photo n'existe pas (404)
     * @throws AccessDeniedException  si elle existe mais n'est pas visible (403)
     */
    @Transactional(readOnly = true) // owner est LAZY : il est chargé ici, dans la transaction
    public Photo findViewable(Long id, String username) {
        Photo photo = photoRepository.findById(id).orElseThrow(() -> new PhotoNotFoundException(id));
        boolean isPublic = photo.getVisibility() == Visibility.PUBLIC;
        boolean isOwner = photo.getOwner().getUsername().equals(username);
        if (!isPublic && !isOwner) {
            throw new AccessDeniedException("Access denied to this photo.");
        }
        return photo;
    }

    /**
     * Les photos de l'utilisateur connecté, les plus récentes d'abord.
     * Le nom vient de Spring Security (jamais d'un paramètre de l'URL) : impossible de lister celles d'un autre.
     *
     * @param page numéro de page, à partir de 0 ; une valeur négative est ramenée à 0
     */
    @Transactional(readOnly = true)
    public Page<Photo> findMine(String username, int page) {
        return photoRepository.findByOwnerUsernameOrderByCreatedAtDescIdDesc(
                username, PageRequest.of(Math.max(page, 0), PAGE_SIZE));
    }

    /** Les photos publiques de tous les utilisateurs, les plus récentes d'abord. */
    @Transactional(readOnly = true)
    public Page<Photo> findPublic(int page) {
        return photoRepository.findByVisibilityOrderByCreatedAtDescIdDesc(
                Visibility.PUBLIC, PageRequest.of(Math.max(page, 0), PAGE_SIZE));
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
