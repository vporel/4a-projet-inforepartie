package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.repository.AlbumRepository;
import com.inforepartie.projet.repository.ShareRepository;
import com.inforepartie.projet.web.dto.AlbumRef;
import com.inforepartie.projet.web.dto.PhotoEditForm;
import com.inforepartie.projet.web.dto.PhotoUploadForm;
import com.inforepartie.projet.web.dto.PhotoView;
import com.inforepartie.projet.repository.PhotoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;

/** Règles métier des photos : relie le stockage des fichiers (disque) et la base. */
@Service
public class PhotoService {

    /** Taille de la colonne original_filename (VARCHAR(255)). */
    private static final int MAX_FILENAME_LENGTH = 255;

    /** Nombre de photos par page de la galerie (multiple de 2, 3 et 4 : grille toujours pleine). */
    static final int PAGE_SIZE = 12;

    private static final Logger log = LoggerFactory.getLogger(PhotoService.class);

    private final PhotoRepository photoRepository;
    private final FileStorageService storage;
    private final SecurityService security;
    private final AlbumRepository albumRepository;
    private final ShareRepository shareRepository;

    public PhotoService(PhotoRepository photoRepository, FileStorageService storage, SecurityService security,
                        AlbumRepository albumRepository, ShareRepository shareRepository) {
        this.photoRepository = photoRepository;
        this.storage = storage;
        this.security = security;
        this.albumRepository = albumRepository;
        this.shareRepository = shareRepository;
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
     * Renvoie une photo si l'utilisateur a le droit de la voir (tableau §5.3, ligne VIEW) :
     * propriétaire, partage (READ, COMMENT ou ADMIN), ou photo publique.
     *
     * @throws PhotoNotFoundException si la photo n'existe pas (404)
     * @throws AccessDeniedException  si elle existe mais n'est pas visible (403)
     */
    @Transactional(readOnly = true) // owner est LAZY : il est chargé ici, dans la transaction
    public Photo findViewable(Long id, String username) {
        Photo photo = find(id);
        security.check(PhotoAction.VIEW, photo, username);
        return photo;
    }

    /** Page d'une photo : ses informations, les boutons autorisés, et les albums (de l'utilisateur) qui la contiennent. */
    @Transactional(readOnly = true)
    public PhotoView getView(Long id, String username) {
        Photo photo = findViewable(id, username);
        var albums = albumRepository.findByOwnerUsernameAndPhotosIdOrderByNameAsc(username, id).stream()
                .map(album -> new AlbumRef(album.getId(), album.getName()))
                .toList();
        return new PhotoView(photo.getId(), photo.getTitle(), photo.getDescription(), photo.getCreatedAt(),
                photo.getVisibility(), photo.getOwner().getUsername(), photo.getOriginalFilename(),
                photo.getSizeBytes(),
                security.isOwner(photo, username),
                security.can(PhotoAction.EDIT, photo, username),
                security.can(PhotoAction.CHANGE_VISIBILITY, photo, username),
                security.can(PhotoAction.DELETE, photo, username),
                albums);
    }

    /** Formulaire de modification prérempli (titre, description, visibilité). */
    @Transactional(readOnly = true)
    public PhotoEditForm editForm(Long id, String username) {
        Photo photo = find(id);
        security.check(PhotoAction.EDIT, photo, username);
        PhotoEditForm form = new PhotoEditForm();
        form.setTitle(photo.getTitle());
        form.setDescription(photo.getDescription());
        form.setVisibility(photo.getVisibility());
        return form;
    }

    /**
     * Modifie titre et description (propriétaire ou partage ADMIN), et la visibilité (propriétaire seulement).
     * Une visibilité envoyée par quelqu'un d'autre que le propriétaire est refusée (403), même si
     * le champ n'était pas dans sa page : on ne fait jamais confiance à ce que le navigateur envoie.
     */
    @Transactional
    public void update(Long id, PhotoEditForm form, String username) {
        Photo photo = find(id);
        security.check(PhotoAction.EDIT, photo, username);
        Visibility visibility = form.getVisibility();
        if (visibility != null && visibility != photo.getVisibility()) {
            security.check(PhotoAction.CHANGE_VISIBILITY, photo, username);
            photo.setVisibility(visibility);
        }
        photo.setTitle(form.getTitle().strip());
        photo.setDescription(blankToNull(form.getDescription()));
        // pas de save() : l'entité est « gérée » par JPA, ses changements sont écrits à la fin de la transaction
    }

    /**
     * Supprime une photo (propriétaire seulement) : sa ligne en base, puis ses deux fichiers.
     *
     * Ordre choisi : la base d'abord, les fichiers APRÈS la validation (commit) de la transaction.
     * - Si la base échoue, la transaction est annulée et les fichiers n'ont pas été touchés : rien n'est perdu.
     * - Si la suppression d'un fichier échoue après le commit, il reste un fichier orphelin : invisible
     *   (plus aucune ligne ne pointe dessus) et sans risque, il est seulement noté dans les logs.
     * L'ordre inverse pourrait laisser une photo en base dont l'image n'existe plus (page cassée).
     * Le ON DELETE CASCADE de la base supprime les lignes liées, jamais les fichiers : d'où ce code.
     */
    @Transactional
    public void delete(Long id, String username) {
        Photo photo = find(id);
        security.check(PhotoAction.DELETE, photo, username);
        String original = photo.getStorageFilename();
        String thumbnail = photo.getThumbnailFilename();

        // Lignes liées. La base le ferait seule (ON DELETE CASCADE), mais JPA doit aussi l'oublier
        // (albums déjà chargés en mémoire) ; et la base H2 des tests n'a pas ces cascades.
        albumRepository.findByPhotosId(id).forEach(album -> album.getPhotos().remove(photo));
        shareRepository.deleteByPhotoId(id);
        photoRepository.delete(photo);
        photoRepository.flush(); // DELETE envoyé maintenant : une erreur SQL arrive ici, avant de toucher aux fichiers

        runAfterCommit(() -> {
            deleteFileAfterCommit(original);
            deleteFileAfterCommit(thumbnail);
        });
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

    private Photo find(Long id) {
        return photoRepository.findById(id).orElseThrow(() -> new PhotoNotFoundException(id));
    }

    /** Exécute l'action quand la transaction en cours est validée ; tout de suite s'il n'y en a pas. */
    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    /** La photo n'existe déjà plus en base : un échec ici ne doit pas faire échouer la suppression. */
    private void deleteFileAfterCommit(String filename) {
        try {
            storage.delete(filename);
        } catch (RuntimeException e) {
            log.warn("Fichier orphelin non supprimé : {}", filename, e);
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
