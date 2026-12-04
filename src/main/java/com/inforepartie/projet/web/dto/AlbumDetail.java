package com.inforepartie.projet.web.dto;

import java.util.List;

/**
 * La page d'un album.
 *
 * @param photos          photos de l'album, les plus récentes d'abord
 * @param availablePhotos photos du propriétaire qui ne sont pas encore dans l'album (formulaire d'ajout)
 */
public record AlbumDetail(Long id, String name, String description,
                          List<PhotoCard> photos, List<PhotoCard> availablePhotos) {
}
