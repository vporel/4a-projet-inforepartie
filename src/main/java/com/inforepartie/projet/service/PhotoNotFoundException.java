package com.inforepartie.projet.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** Aucune photo avec cet identifiant. Spring répond alors 404 grâce à @ResponseStatus. */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class PhotoNotFoundException extends RuntimeException {

    public PhotoNotFoundException(Long id) {
        super("Photo introuvable : " + id);
    }
}
