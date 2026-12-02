package com.inforepartie.projet.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Le fichier demandé n'existe pas (ou plus) dans le dossier de stockage.
 * Spring répond alors 404 grâce à @ResponseStatus.
 */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class StoredFileNotFoundException extends RuntimeException {

    public StoredFileNotFoundException(String filename) {
        super("Fichier introuvable : " + filename);
    }
}
