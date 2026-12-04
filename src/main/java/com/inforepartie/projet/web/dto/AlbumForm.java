package com.inforepartie.projet.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** Formulaire de création d'album (jamais lié directement à l'entité Album). */
@Getter
@Setter
public class AlbumForm {

    @NotBlank(message = "Name is required.")
    @Size(max = 100, message = "Name must be at most 100 characters.") // VARCHAR(100)
    private String name;

    @Size(max = 2000, message = "Description must be at most 2000 characters.")
    private String description;
}
