package com.inforepartie.projet.web.dto;

/**
 * Un album dans la liste « Mes albums ».
 *
 * @param coverPhotoId photo affichée en couverture (la plus récente), null si l'album est vide
 */
public record AlbumSummary(Long id, String name, String description, int photoCount, Long coverPhotoId) {
}
