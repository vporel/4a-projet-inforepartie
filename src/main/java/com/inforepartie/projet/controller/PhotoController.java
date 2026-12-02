package com.inforepartie.projet.controller;

import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.dto.PhotoUploadForm;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** Pages web des photos. Le contrôleur reste fin : le travail est fait par PhotoService. */
@Controller
@RequestMapping("/photos")
public class PhotoController {

    /** Affiche le formulaire d'envoi, vide (visibilité « privée » cochée par défaut). */
    @GetMapping("/new")
    public String uploadForm(Model model) {
        model.addAttribute("form", new PhotoUploadForm());
        model.addAttribute("visibilities", Visibility.values());
        return "photos/upload"; // -> templates/photos/upload.html
    }
}
