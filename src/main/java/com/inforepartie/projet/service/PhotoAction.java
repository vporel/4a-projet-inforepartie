package com.inforepartie.projet.service;

/** Les lignes du tableau « Qui peut faire quoi sur une photo » (sujet, §5.3). */
public enum PhotoAction {
    /** Voir la photo, sa miniature, ses commentaires. */
    VIEW,
    /** Ajouter un commentaire. */
    COMMENT,
    /** Modifier titre et description. */
    EDIT,
    /** Gérer les partages. */
    MANAGE_SHARES,
    /** Changer la visibilité (PRIVATE / PUBLIC). */
    CHANGE_VISIBILITY,
    /** Supprimer la photo. */
    DELETE
}
