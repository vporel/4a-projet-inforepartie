package com.inforepartie.projet.web.dto;

import com.inforepartie.projet.domain.entity.Visibility;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.web.multipart.MultipartFile;

/**
 * Données du formulaire d'envoi de photo.
 * On ne lie jamais le formulaire directement à l'entité Photo : un visiteur pourrait
 * sinon remplir id, owner, storageFilename... en ajoutant des champs à la requête.
 * Classe avec setters (pas un record) : Spring et Thymeleaf (th:field) en ont besoin.
 */
@Getter
@Setter
public class PhotoUploadForm {

    @NotBlank(message = "Title is required.")
    @Size(max = 100, message = "Title must be at most 100 characters.") // VARCHAR(100)
    private String title;

    @Size(max = 2000, message = "Description must be at most 2000 characters.")
    private String description;

    @NotNull(message = "Choose a visibility.")
    private Visibility visibility = Visibility.PRIVATE; // privée par défaut

    /** Type, taille et contenu vérifiés par FileStorageService, pas ici. */
    private MultipartFile file;
}
