package com.inforepartie.projet.web.dto;

import com.inforepartie.projet.domain.entity.Visibility;

import java.time.Instant;
import java.util.List;

/**
 * La page d'une photo (DTO). Les booléens can... viennent de SecurityService : ils servent seulement
 * à afficher ou cacher les boutons. Le serveur revérifie les droits à chaque action.
 *
 * @param albums les albums DE L'UTILISATEUR CONNECTÉ qui contiennent la photo (un album est privé)
 */
public record PhotoView(Long id, String title, String description, Instant createdAt, Visibility visibility,
                        String ownerUsername, String originalFilename, long sizeBytes,
                        boolean mine, boolean canEdit, boolean canChangeVisibility, boolean canDelete,
                        List<AlbumRef> albums) {
}
