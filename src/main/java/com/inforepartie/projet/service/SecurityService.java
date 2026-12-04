package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.Album;
import com.inforepartie.projet.domain.entity.PermissionLevel;
import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.Share;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.repository.ShareRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Point unique des vérifications de droits (sujet, §3.2 et §5.3 règle 8) :
 * les services l'appellent AVANT d'agir. Masquer un bouton dans la page ne protège rien,
 * car on peut toujours envoyer la requête à la main.
 *
 * Tableau §5.3 (Oui = autorisé) :
 * <pre>
 *  Action             | Propriétaire | Partagé READ | Partagé COMMENT | Partagé ADMIN | Autre, photo PUBLIC
 *  VIEW               | Oui          | Oui          | Oui             | Oui           | Oui
 *  COMMENT            | Oui          | Non          | Oui             | Oui           | Non
 *  EDIT               | Oui          | Non          | Non             | Oui           | Non
 *  MANAGE_SHARES      | Oui          | Non          | Non             | Oui           | Non
 *  CHANGE_VISIBILITY  | Oui          | Non          | Non             | Non           | Non
 *  DELETE             | Oui          | Non          | Non             | Non           | Non
 * </pre>
 * Le niveau de partage ADMIN est un droit sur UNE photo : rien à voir avec le rôle ADMIN du site,
 * qui ne donne aucun accès aux photos privées des autres (règle 4).
 */
@Service
public class SecurityService {

    private final ShareRepository shareRepository;

    public SecurityService(ShareRepository shareRepository) {
        this.shareRepository = shareRepository;
    }

    /** L'utilisateur peut-il faire cette action sur cette photo ? (une colonne du tableau ci-dessus) */
    public boolean can(PhotoAction action, Photo photo, String username) {
        if (isOwner(photo, username)) {
            return true; // colonne « Propriétaire » : Oui partout
        }
        PermissionLevel level = shareRepository.findByPhotoIdAndUserUsername(photo.getId(), username)
                .map(Share::getPermissionLevel)
                .orElse(null); // null : la photo n'est pas partagée avec lui
        return switch (action) {
            case VIEW -> level != null || photo.getVisibility() == Visibility.PUBLIC;
            case COMMENT -> level == PermissionLevel.COMMENT || level == PermissionLevel.ADMIN;
            case EDIT, MANAGE_SHARES -> level == PermissionLevel.ADMIN;
            case CHANGE_VISIBILITY, DELETE -> false; // propriétaire seulement
        };
    }

    /** Comme can(), mais refuse l'action : AccessDeniedException -> 403. */
    public void check(PhotoAction action, Photo photo, String username) {
        if (!can(action, photo, username)) {
            throw new AccessDeniedException("Access denied to this photo.");
        }
    }

    public boolean isOwner(Photo photo, String username) {
        return photo.getOwner().getUsername().equals(username);
    }

    /** Règle 6 : un album n'est visible (et modifiable) que par son propriétaire. */
    public void checkAlbumOwner(Album album, String username) {
        if (!album.getOwner().getUsername().equals(username)) {
            throw new AccessDeniedException("Access denied to this album."); // -> 403
        }
    }

    /** Seul le propriétaire d'une photo peut la ranger dans un de ses albums. */
    public void checkPhotoOwner(Photo photo, String username) {
        if (!isOwner(photo, username)) {
            throw new AccessDeniedException("Access denied to this photo.");
        }
    }
}
