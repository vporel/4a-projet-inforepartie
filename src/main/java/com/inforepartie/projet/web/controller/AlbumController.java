package com.inforepartie.projet.web.controller;

import com.inforepartie.projet.service.AlbumService;
import com.inforepartie.projet.web.dto.AlbumForm;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.List;

/**
 * Pages des albums. Le contrôleur ne voit que des DTO ; les droits sont vérifiés dans AlbumService
 * (via SecurityService) : un album d'un autre utilisateur donne 403, même en tapant l'URL à la main.
 */
@Controller
@RequestMapping("/albums")
public class AlbumController {

    private final AlbumService albumService;

    public AlbumController(AlbumService albumService) {
        this.albumService = albumService;
    }

    /** Liste « Mes albums », avec le formulaire de création. */
    @GetMapping
    public String list(Principal principal, Model model) {
        model.addAttribute("form", new AlbumForm());
        model.addAttribute("albums", albumService.findMine(principal.getName()));
        return "albums/list";
    }

    /** Création : erreurs -> on réaffiche la liste avec les messages ; sinon -> la page du nouvel album. */
    @PostMapping
    public String create(@Valid @ModelAttribute("form") AlbumForm form, BindingResult result,
                         Principal principal, Model model, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("albums", albumService.findMine(principal.getName()));
            return "albums/list";
        }
        Long id = albumService.create(form, principal.getName());
        redirect.addFlashAttribute("success", "Album created. Now add some photos.");
        return "redirect:/albums/" + id;
    }

    /** Page d'un album : ses photos et le formulaire d'ajout. */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Principal principal, Model model) {
        model.addAttribute("album", albumService.get(id, principal.getName()));
        return "albums/detail";
    }

    /** Ajoute les photos cochées. Aucune case cochée : le paramètre est absent, d'où required = false. */
    @PostMapping("/{id}/photos")
    public String addPhotos(@PathVariable Long id, @RequestParam(name = "photoIds", required = false) List<Long> photoIds,
                            Principal principal, RedirectAttributes redirect) {
        if (photoIds == null || photoIds.isEmpty()) {
            redirect.addFlashAttribute("error", "Select at least one photo.");
        } else {
            albumService.addPhotos(id, photoIds, principal.getName());
            redirect.addFlashAttribute("success", photoIds.size() == 1 ? "Photo added." : "Photos added.");
        }
        return "redirect:/albums/" + id;
    }

    /** Retire une photo de l'album (POST, pas GET : une action qui modifie passe par un formulaire avec CSRF). */
    @PostMapping("/{id}/photos/{photoId}/remove")
    public String removePhoto(@PathVariable Long id, @PathVariable Long photoId, Principal principal,
                              RedirectAttributes redirect) {
        albumService.removePhoto(id, photoId, principal.getName());
        redirect.addFlashAttribute("success", "Photo removed from the album.");
        return "redirect:/albums/" + id;
    }

    /** Supprime l'album ; les photos restent dans « Mes photos ». */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        albumService.delete(id, principal.getName());
        redirect.addFlashAttribute("success", "Album deleted. Its photos were not deleted.");
        return "redirect:/albums";
    }
}
