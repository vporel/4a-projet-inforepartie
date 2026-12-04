package com.inforepartie.projet.web.dto;

import com.inforepartie.projet.domain.entity.Visibility;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * Formulaire de modification d'une photo. Pas de fichier : on ne remplace pas l'image.
 * visibility peut être null : le champ n'est affiché qu'au propriétaire (seul autorisé à la changer).
 */
@Getter
@Setter
public class PhotoEditForm {

    @NotBlank(message = "Title is required.")
    @Size(max = 100, message = "Title must be at most 100 characters.")
    private String title;

    @Size(max = 2000, message = "Description must be at most 2000 characters.")
    private String description;

    private Visibility visibility;
}
