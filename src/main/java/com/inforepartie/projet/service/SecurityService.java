package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.Album;
import com.inforepartie.projet.domain.entity.Photo;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Point unique des vérifications de droits (sujet, §3.2 et §5.3 règle 8) :
 * les services l'appellent AVANT d'agir. Masquer un bouton dans la page ne protège rien,
 * car on peut toujours envoyer la requête à la main.
 * Les règles du tableau §5.3 (partages READ / COMMENT / ADMIN) y seront ajoutées.
 */
@Service
public class SecurityService {

    /** Règle 6 : un album n'est visible (et modifiable) que par son propriétaire. */
    public void checkAlbumOwner(Album album, String username) {
        if (!album.getOwner().getUsername().equals(username)) {
            throw new AccessDeniedException("Access denied to this album."); // -> 403
        }
    }

    /** Seul le propriétaire d'une photo peut la ranger dans un de ses albums. */
    public void checkPhotoOwner(Photo photo, String username) {
        if (!photo.getOwner().getUsername().equals(username)) {
            throw new AccessDeniedException("Access denied to this photo.");
        }
    }
}
