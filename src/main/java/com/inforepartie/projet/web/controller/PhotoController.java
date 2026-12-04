package com.inforepartie.projet.web.controller;

import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.web.dto.PhotoEditForm;
import com.inforepartie.projet.web.dto.PhotoUploadForm;
import com.inforepartie.projet.web.dto.PhotoView;
import com.inforepartie.projet.repository.UserRepository;
import com.inforepartie.projet.service.AlbumService;
import com.inforepartie.projet.service.FileStorageService;
import com.inforepartie.projet.service.PhotoService;
import com.inforepartie.projet.service.StorageException;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

/** Pages web des photos. Le contrôleur reste fin : le travail est fait par PhotoService. */
@Controller
@RequestMapping("/photos")
public class PhotoController {

    private final PhotoService photoService;
    private final UserRepository userRepository;
    private final FileStorageService storage;
    private final AlbumService albumService;

    public PhotoController(PhotoService photoService, UserRepository userRepository, FileStorageService storage,
                           AlbumService albumService) {
        this.photoService = photoService;
        this.userRepository = userRepository;
        this.storage = storage;
        this.albumService = albumService;
    }

    /** Taille maximale d'une photo, pour la vérification dans le navigateur (une seule valeur, celle du serveur). */
    @ModelAttribute("maxFileSize")
    public long maxFileSize() {
        return FileStorageService.MAX_FILE_SIZE;
    }

    /** Ajouté au modèle de CHAQUE page de ce contrôleur (choix de visibilité du formulaire). */
    @ModelAttribute("visibilities")
    public Visibility[] visibilities() {
        return Visibility.values();
    }

    /**
     * Galerie « Mes photos » : miniatures des photos de l'utilisateur connecté, 12 par page.
     * /photos?page=1 affiche la 2e page (la numérotation commence à 0 côté Spring).
     */
    @GetMapping
    public String myPhotos(@RequestParam(defaultValue = "0") int page, Principal principal, Model model) {
        model.addAttribute("photos", photoService.findMine(principal.getName(), page));
        model.addAttribute("albums", albumService.findMine(principal.getName())); // menu « Add to album »
        model.addAttribute("mine", true);
        return "photos/list"; // -> templates/photos/list.html
    }

    /**
     * Menu « Add to album » d'une carte : range la photo dans l'album choisi, puis revient à la même page
     * de la galerie. Les droits sont vérifiés par AlbumService (album ET photo à l'utilisateur connecté).
     * On ne redirige que vers /photos?page=N (un entier) : jamais vers une adresse fournie par la requête.
     */
    @PostMapping("/{id}/albums")
    public String addToAlbum(@PathVariable Long id, @RequestParam Long albumId,
                             @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "false") boolean fromPhotoPage,
                             Principal principal, RedirectAttributes redirect) {
        int added = albumService.addPhotos(albumId, List.of(id), principal.getName());
        redirect.addFlashAttribute("success",
                added > 0 ? "Photo added to the album." : "This photo is already in that album.");
        return fromPhotoPage ? "redirect:/photos/" + id : "redirect:/photos?page=" + Math.max(page, 0);
    }

    /** Page d'une photo : grande image, titre, description, et les boutons que l'utilisateur a le droit d'utiliser. */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Principal principal, Model model) {
        PhotoView photo = photoService.getView(id, principal.getName()); // 403 / 404 si besoin
        model.addAttribute("photo", photo);
        if (photo.mine()) {
            model.addAttribute("albums", albumService.findMine(principal.getName())); // menu « Add to album »
        }
        return "photos/detail";
    }

    /** Formulaire de modification (propriétaire ou partage ADMIN). */
    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long id, Principal principal, Model model) {
        model.addAttribute("form", photoService.editForm(id, principal.getName()));
        model.addAttribute("photo", photoService.getView(id, principal.getName()));
        return "photos/edit";
    }

    @PostMapping("/{id}/edit")
    public String edit(@PathVariable Long id, @Valid @ModelAttribute("form") PhotoEditForm form, BindingResult result,
                       Principal principal, Model model, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            model.addAttribute("photo", photoService.getView(id, principal.getName()));
            return "photos/edit";
        }
        photoService.update(id, form, principal.getName());
        redirect.addFlashAttribute("success", "Photo updated.");
        return "redirect:/photos/" + id;
    }

    /** Suppression (propriétaire seulement) : la photo, ses fichiers, ses liens avec les albums et les partages. */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, Principal principal, RedirectAttributes redirect) {
        photoService.delete(id, principal.getName());
        redirect.addFlashAttribute("success", "Photo deleted.");
        return "redirect:/photos";
    }

    /** Galerie publique : les photos PUBLIC de tous les utilisateurs (même page HTML, avec le nom du propriétaire). */
    @GetMapping("/public")
    public String publicPhotos(@RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("photos", photoService.findPublic(page));
        model.addAttribute("mine", false);
        return "photos/list";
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
        User owner = userRepository.findByUsername(principal.getName())
                .orElseThrow(() -> new IllegalStateException("Logged-in user not found."));
        try {
            photoService.upload(form, owner);
        } catch (StorageException e) {
            // Fichier refusé (format, taille, illisible...) : message affiché sous le champ fichier
            result.rejectValue("file", "storage", e.getMessage());
            return "photos/upload";
        }
        redirect.addFlashAttribute("success", "Photo uploaded.");
        return "redirect:/photos"; // la nouvelle photo apparaît en premier dans la galerie
    }

    /** Image en taille réelle, après vérification des droits. */
    @GetMapping("/{id}/image")
    public ResponseEntity<Resource> image(@PathVariable Long id, Principal principal) {
        Photo photo = photoService.findViewable(id, principal.getName());
        return serve(photo.getStorageFilename(), photo.getContentType());
    }

    /** Miniature (toujours en JPEG), après vérification des droits. */
    @GetMapping("/{id}/thumbnail")
    public ResponseEntity<Resource> thumbnail(@PathVariable Long id, Principal principal) {
        Photo photo = photoService.findViewable(id, principal.getName());
        if (photo.getThumbnailFilename() == null) { // pas de miniature : on renvoie l'original
            return serve(photo.getStorageFilename(), photo.getContentType());
        }
        return serve(photo.getThumbnailFilename(), MediaType.IMAGE_JPEG_VALUE);
    }

    /**
     * Envoie un fichier avec le type enregistré en base (détecté par Tika à l'envoi),
     * jamais deviné à partir du nom. L'en-tête « X-Content-Type-Options: nosniff »
     * (le navigateur ne doit pas deviner le type lui-même) est déjà ajouté par Spring Security.
     */
    private ResponseEntity<Resource> serve(String filename, String contentType) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .body(storage.load(filename));
    }
}
