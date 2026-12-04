package com.inforepartie.projet.web.dto;

import com.inforepartie.projet.domain.entity.Visibility;

import java.time.Instant;

/**
 * Ce qu'une page affiche d'une photo dans une grille (DTO).
 * Record : objet immuable, Java génère constructeur, accesseurs (id(), title()...), equals et toString.
 */
public record PhotoCard(Long id, String title, Instant createdAt, Visibility visibility) {
}
