package com.inforepartie.projet.web.dto;

/** Lien vers un album (id + nom), par exemple « dans vos albums : Vacances ». */
public record AlbumRef(Long id, String name) {
}
