package com.inforepartie.projet.service;

/**
 * Résultat d'un enregistrement sur le disque : ce qu'il faut ensuite écrire en base.
 *
 * @param storageFilename   nom sur le disque (UUID + extension), jamais le nom d'origine
 * @param thumbnailFilename nom de la miniature (autre UUID, toujours .jpg)
 * @param contentType       type MIME détecté par le contenu (image/jpeg...)
 * @param sizeBytes         taille réellement écrite sur le disque
 */
public record StoredFile(String storageFilename, String thumbnailFilename, String contentType, long sizeBytes) {
}
