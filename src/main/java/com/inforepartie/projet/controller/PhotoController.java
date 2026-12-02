package com.inforepartie.projet.controller;

import com.inforepartie.projet.domain.entity.Utilisateur;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.dto.PhotoUploadForm;
import com.inforepartie.projet.repository.UserRepository;
import com.inforepartie.projet.service.PhotoService;
import com.inforepartie.projet.service.StorageException;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;

/** Pages web des photos. Le contrôleur reste fin : le travail est fait par PhotoService. */
@Controller
@RequestMapping("/photos")
public class PhotoController {

    private final PhotoService photoService;
    private final UserRepository userRepository;

    public PhotoController(PhotoService photoService, UserRepository userRepository) {
        this.photoService = photoService;
        this.userRepository = userRepository;
    }

    /** Ajouté au modèle de CHAQUE page de ce contrôleur (choix de visibilité du formulaire). */
    @ModelAttribute("visibilities")
    public Visibility[] visibilities() {
        return Visibility.values();
    }

    /** Affiche le formulaire d'envoi, vide (visibilité « privée » cochée par défaut). */
    @GetMapping("/new")
    public String uploadForm(Model model) {
        model.addAttribute("form", new PhotoUploadForm());
        return "photos/upload"; // -> templates/photos/upload.html
    }

    /**
     * Reçoit le formulaire. En cas d'erreur, on réaffiche la page avec les messages ;
     * en cas de succès, on redirige (pattern Post/Redirect/Get : F5 ne renvoie pas la photo).
     *
     * @param principal utilisateur connecté, fourni par Spring Security
     */
    @PostMapping
    public String upload(@Valid @ModelAttribute("form") PhotoUploadForm form, BindingResult result,
                         Principal principal, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            return "photos/upload"; // erreurs de @NotBlank, @Size...
        }
        Utilisateur owner = userRepository.findByUsername(principal.getName())
                .orElseThrow(() -> new IllegalStateException("Utilisateur connecté introuvable."));
        try {
            photoService.upload(form, owner);
        } catch (StorageException e) {
            // Fichier refusé (format, taille, illisible...) : message affiché sous le champ fichier
            result.rejectValue("file", "storage", e.getMessage());
            return "photos/upload";
        }
        redirect.addFlashAttribute("success", "Photo envoyée.");
        return "redirect:/photos/new"; // provisoire : la page de la photo n'existe pas encore
    }
}
