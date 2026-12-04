package com.inforepartie.projet.service;

/**
 * Erreur d'envoi ou de stockage d'un fichier.
 * Le message est destiné à l'utilisateur (ex : « Format refusé ») :
 * il ne doit jamais contenir de chemin disque ni de détail technique.
 */
public class StorageException extends RuntimeException {

    /** Erreur prévue (fichier vide, type refusé...) : un message suffit. */
    public StorageException(String message) {
        super(message);
    }

    /** Erreur technique (disque plein...) : on garde la cause pour les logs. */
    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
