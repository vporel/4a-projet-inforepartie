package com.inforepartie.projet.service;

/**
 * Le fichier demandé n'existe pas (ou plus) dans le dossier de stockage.
 * Sera traduit en erreur HTTP 404 par la couche web.
 */
public class StoredFileNotFoundException extends RuntimeException {

    public StoredFileNotFoundException(String filename) {
        super("Fichier introuvable : " + filename);
    }
}
