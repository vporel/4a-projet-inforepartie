package com.inforepartie.projet.web.controller;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Gestion globale des erreurs (sujet, §3.1) : s'applique à tous les contrôleurs.
 * Les autres erreurs (403, 404, 413 levé avant Spring MVC, 500...) sont affichées par les pages
 * templates/error/*.html, que Spring Boot choisit d'après le code HTTP.
 */
@ControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Envoi trop gros détecté par Spring MVC : on revient au formulaire avec un message clair,
     * au lieu d'une page d'erreur technique.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String uploadTooLarge(RedirectAttributes redirect) {
        redirect.addFlashAttribute("error", "File too large: 10 MB maximum.");
        return "redirect:/photos/new";
    }
}
