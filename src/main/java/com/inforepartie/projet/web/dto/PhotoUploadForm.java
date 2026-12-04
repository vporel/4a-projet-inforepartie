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

    @NotBlank(message = "Le titre est obligatoire.")
    @Size(max = 100, message = "Le titre ne doit pas dépasser 100 caractères.") // VARCHAR(100)
    private String title;

    @Size(max = 2000, message = "La description ne doit pas dépasser 2000 caractères.")
    private String description;

    @NotNull(message = "Choisissez une visibilité.")
    private Visibility visibility = Visibility.PRIVATE; // privée par défaut

    /** Type, taille et contenu vérifiés par FileStorageService, pas ici. */
    private MultipartFile file;
}
