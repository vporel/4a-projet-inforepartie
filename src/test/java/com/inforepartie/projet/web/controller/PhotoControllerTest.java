package com.inforepartie.projet.web.controller;

import com.inforepartie.projet.config.SecurityConfig;
import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.web.dto.AlbumRef;
import com.inforepartie.projet.web.dto.AlbumSummary;
import com.inforepartie.projet.web.dto.PhotoEditForm;
import com.inforepartie.projet.web.dto.PhotoView;
import com.inforepartie.projet.repository.UserRepository;
import com.inforepartie.projet.service.AlbumService;
import com.inforepartie.projet.service.FileStorageService;
import com.inforepartie.projet.service.PhotoNotFoundException;
import com.inforepartie.projet.service.PhotoService;
import com.inforepartie.projet.service.StorageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Tests de la couche web seule : @WebMvcTest démarre les contrôleurs, Thymeleaf et Spring Security,
 * mais pas la base. Les services sont remplacés par des « mocks » Mockito dont on choisit les réponses.
 */
@WebMvcTest(PhotoController.class)
@Import(SecurityConfig.class) // la vraie configuration de sécurité, pas celle par défaut
@WithMockUser("alice") // chaque test est fait par un utilisateur connecté nommé alice
class PhotoControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PhotoService photoService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private FileStorageService storage;

    @MockitoBean
    private AlbumService albumService;

    private final User alice = new User();

    /** Le contenu n'a pas d'importance : PhotoService est simulé. */
    private final MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1});

    @BeforeEach
    void aliceExists() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
    }

    @Test
    void formPageContainsCsrfToken() throws Exception {
        mvc.perform(get("/photos/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/upload"))
                // le jeton du formulaire d'envoi, pas celui du bouton Déconnexion du layout
                .andExpect(content().string(containsString(
                        "enctype=\"multipart/form-data\"><input type=\"hidden\" name=\"_csrf\"")));
    }

    @Test
    void validUploadRedirectsWithMessage() throws Exception {
        mvc.perform(multipart("/photos").file(file)
                        .param("title", "Vacances").param("visibility", "PUBLIC")
                        .with(csrf()))
                .andExpect(redirectedUrl("/photos"))
                .andExpect(flash().attribute("success", "Photo uploaded."));

        verify(photoService).upload(any(), same(alice)); // le propriétaire est bien l'utilisateur connecté
    }

    @Test
    void uploadWithoutCsrfTokenIsForbidden() throws Exception {
        mvc.perform(multipart("/photos").file(file).param("title", "Vacances"))
                .andExpect(status().isForbidden());

        verify(photoService, never()).upload(any(), any());
    }

    @Test
    void blankTitleShowsFormAgain() throws Exception {
        mvc.perform(multipart("/photos").file(file)
                        .param("title", "   ").param("visibility", "PUBLIC")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/upload"))
                .andExpect(model().attributeHasFieldErrors("form", "title"))
                .andExpect(content().string(containsString("Title is required.")));

        verify(photoService, never()).upload(any(), any());
    }

    @Test
    void refusedFileShowsMessageUnderFileField() throws Exception {
        when(photoService.upload(any(), any()))
                .thenThrow(new StorageException("Format not allowed: only JPEG, PNG, GIF and WebP are accepted."));

        mvc.perform(multipart("/photos").file(file)
                        .param("title", "Vacances").param("visibility", "PUBLIC")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/upload"))
                .andExpect(model().attributeHasFieldErrors("form", "file"))
                // Bootstrap cache le message si le champ n'a pas la classe is-invalid
                .andExpect(content().string(containsString("is-invalid")))
                .andExpect(content().string(containsString("Format not allowed")));
    }

    @Test
    @WithAnonymousUser // personne n'est connecté
    void anonymousUserCannotUpload() throws Exception {
        mvc.perform(multipart("/photos").file(file)
                        .param("title", "Vacances").param("visibility", "PUBLIC")
                        .with(csrf()))
                .andExpect(redirectedUrl("/login"));

        verify(photoService, never()).upload(any(), any());
    }

    @Test
    void imageIsServedWithContentTypeFromDatabase() throws Exception {
        Photo photo = photo("abc.png", "image/png");
        when(photoService.findViewable(1L, "alice")).thenReturn(photo);
        when(storage.load("abc.png")).thenReturn(new ByteArrayResource(new byte[]{1, 2, 3}));

        mvc.perform(get("/photos/1/image"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff")) // ajouté par Spring Security
                .andExpect(content().bytes(new byte[]{1, 2, 3}));
    }

    @Test
    void thumbnailIsAlwaysJpeg() throws Exception {
        Photo photo = photo("abc.png", "image/png");
        photo.setThumbnailFilename("mini.jpg");
        when(photoService.findViewable(1L, "alice")).thenReturn(photo);
        when(storage.load("mini.jpg")).thenReturn(new ByteArrayResource(new byte[]{4}));

        mvc.perform(get("/photos/1/thumbnail"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"));
    }

    @Test
    void photoOfSomeoneElseIsForbidden() throws Exception {
        when(photoService.findViewable(1L, "alice")).thenThrow(new AccessDeniedException("refusé"));

        mvc.perform(get("/photos/1/image"))
                .andExpect(status().isForbidden());

        verify(storage, never()).load(any()); // le fichier n'est même pas lu
    }

    @Test
    void unknownPhotoIsNotFound() throws Exception {
        when(photoService.findViewable(999L, "alice")).thenThrow(new PhotoNotFoundException(999L));

        mvc.perform(get("/photos/999/image"))
                .andExpect(status().isNotFound());
    }

    @Test
    void myPhotosPageShowsThumbnailsOfConnectedUser() throws Exception {
        Photo photo = photo("abc.png", "image/png");
        photo.setId(7L);
        photo.setTitle("<script>alert(1)</script>"); // titre piégé
        photo.setCreatedAt(Instant.parse("2027-01-08T10:00:00Z"));
        when(photoService.findMine("alice", 0)).thenReturn(new PageImpl<>(List.of(photo), PageRequest.of(0, 12), 1));

        mvc.perform(get("/photos"))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/list"))
                .andExpect(content().string(containsString("src=\"/photos/7/thumbnail\"")))
                .andExpect(content().string(containsString("08/01/2027")))
                // le titre est échappé par Thymeleaf : affiché comme du texte, jamais exécuté
                .andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert(1)"))))
                .andExpect(content().string(not(containsString("Next")))); // une seule page : pas de pagination
    }

    @Test
    void myPhotosPageWithoutPhotosShowsMessage() throws Exception {
        when(photoService.findMine("alice", 0)).thenReturn(Page.empty(PageRequest.of(0, 12)));

        mvc.perform(get("/photos"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("any photos yet")));
    }

    @Test
    void secondPageHasPreviousAndNextLinks() throws Exception {
        Photo photo = photo("abc.png", "image/png");
        photo.setId(1L);
        photo.setTitle("Vacances");
        photo.setCreatedAt(Instant.now());
        // page 2 (numéro 1) sur 3 : 12 + 12 + 1 = 25 photos au total
        when(photoService.findMine("alice", 1)).thenReturn(new PageImpl<>(List.of(photo), PageRequest.of(1, 12), 25));

        mvc.perform(get("/photos").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Page 2 / 3")))
                .andExpect(content().string(containsString("href=\"/photos?page=0\"")))
                .andExpect(content().string(containsString("href=\"/photos?page=2\"")));
    }

    @Test
    @WithAnonymousUser
    void anonymousUserIsSentToLoginForMyPhotos() throws Exception {
        mvc.perform(get("/photos"))
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void publicPhotosPageShowsOwnerName() throws Exception {
        User bob = new User();
        bob.setUsername("bob");
        Photo photo = photo("abc.png", "image/png");
        photo.setId(3L);
        photo.setTitle("Montagne");
        photo.setVisibility(Visibility.PUBLIC);
        photo.setCreatedAt(Instant.now());
        photo.setOwner(bob);
        // 2 pages de 12 : le lien « Suivant » doit rester dans la galerie publique
        when(photoService.findPublic(0)).thenReturn(new PageImpl<>(List.of(photo), PageRequest.of(0, 12), 13));

        mvc.perform(get("/photos/public"))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/list"))
                .andExpect(content().string(containsString("Public photos")))
                .andExpect(content().string(containsString("by bob")))
                .andExpect(content().string(containsString("src=\"/photos/3/thumbnail\"")))
                .andExpect(content().string(containsString("href=\"/photos/public?page=1\"")));
    }

    @Test
    void tooLargeUploadReturnsToFormWithClearMessage() throws Exception {
        when(photoService.upload(any(), any())).thenThrow(new MaxUploadSizeExceededException(10L * 1024 * 1024));

        mvc.perform(multipart("/photos").file(file)
                        .param("title", "Vacances").param("visibility", "PUBLIC")
                        .with(csrf()))
                .andExpect(redirectedUrl("/photos/new")) // GlobalExceptionHandler, pas une page technique
                .andExpect(flash().attribute("error", "File too large: 10 MB maximum."));
    }

    @Test
    void formPageGivesTheSizeLimitToTheBrowserCheck() throws Exception {
        mvc.perform(get("/photos/new"))
                .andExpect(content().string(containsString("data-max-bytes=\"10485760\"")))
                .andExpect(content().string(containsString("id=\"file-size-error\"")));
    }

    @Test
    void myPhotosHaveAnAddToAlbumMenuWithMyAlbums() throws Exception {
        Photo photo = photo("abc.png", "image/png");
        photo.setId(7L);
        photo.setTitle("Plage");
        photo.setCreatedAt(Instant.now());
        when(photoService.findMine("alice", 0)).thenReturn(new PageImpl<>(List.of(photo), PageRequest.of(0, 12), 1));
        when(albumService.findMine("alice")).thenReturn(List.of(new AlbumSummary(4L, "Vacances", null, 0, null)));

        mvc.perform(get("/photos"))
                .andExpect(content().string(containsString("Add to album")))
                .andExpect(content().string(containsString("action=\"/photos/7/albums\"")))
                .andExpect(content().string(containsString("name=\"albumId\" value=\"4\"")))
                .andExpect(content().string(containsString(">Vacances</button>")));
    }

    @Test
    void addToAlbumAddsThePhotoAndReturnsToTheSamePage() throws Exception {
        when(albumService.addPhotos(4L, List.of(7L), "alice")).thenReturn(1);

        mvc.perform(post("/photos/7/albums").param("albumId", "4").param("page", "2").with(csrf()))
                .andExpect(redirectedUrl("/photos?page=2"))
                .andExpect(flash().attribute("success", "Photo added to the album."));
    }

    @Test
    void addingAPhotoAlreadyInTheAlbumSaysSo() throws Exception {
        when(albumService.addPhotos(4L, List.of(7L), "alice")).thenReturn(0);

        mvc.perform(post("/photos/7/albums").param("albumId", "4").with(csrf()))
                .andExpect(redirectedUrl("/photos?page=0"))
                .andExpect(flash().attribute("success", "This photo is already in that album."));
    }

    @Test
    void addToSomeoneElsesAlbumIsForbidden() throws Exception {
        when(albumService.addPhotos(4L, List.of(7L), "alice")).thenThrow(new AccessDeniedException("refusé"));

        mvc.perform(post("/photos/7/albums").param("albumId", "4").with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void publicPhotosHaveNoAddToAlbumMenu() throws Exception {
        when(photoService.findPublic(0)).thenReturn(Page.empty(PageRequest.of(0, 12)));

        mvc.perform(get("/photos/public"))
                .andExpect(content().string(not(containsString("Add to album"))));
    }

    @Test
    void ownerSeesPhotoPageWithAllButtons() throws Exception {
        when(photoService.getView(7L, "alice")).thenReturn(photoView(true, true, true, true));
        when(albumService.findMine("alice")).thenReturn(List.of(new AlbumSummary(4L, "Vacances", null, 1, 7L)));

        mvc.perform(get("/photos/7"))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/detail"))
                .andExpect(content().string(containsString("src=\"/photos/7/image\"")))
                .andExpect(content().string(containsString("Sunset&lt;b&gt;"))) // titre échappé
                .andExpect(content().string(containsString("href=\"/photos/7/edit\"")))
                .andExpect(content().string(containsString("action=\"/photos/7/delete\"")))
                .andExpect(content().string(containsString("Add to album")))
                .andExpect(content().string(containsString("href=\"/albums/4\""))) // « In albums »
                .andExpect(content().string(containsString("1.9 MB")));             // 2 000 000 octets
    }

    @Test
    void viewerOfPublicPhotoSeesNoButtons() throws Exception {
        when(photoService.getView(7L, "alice")).thenReturn(photoView(false, false, false, false));

        mvc.perform(get("/photos/7"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bob"))) // propriétaire affiché
                .andExpect(content().string(not(containsString("/photos/7/edit"))))
                .andExpect(content().string(not(containsString("/photos/7/delete"))))
                .andExpect(content().string(not(containsString("Add to album"))));
    }

    @Test
    void photoPageOfInaccessiblePhotoIsForbidden() throws Exception {
        when(photoService.getView(7L, "alice")).thenThrow(new AccessDeniedException("refusé"));

        mvc.perform(get("/photos/7")).andExpect(status().isForbidden());
    }

    @Test
    void editFormIsPrefilledAndHidesVisibilityForSharedAdmin() throws Exception {
        PhotoEditForm form = new PhotoEditForm();
        form.setTitle("Sunset");
        when(photoService.editForm(7L, "alice")).thenReturn(form);
        when(photoService.getView(7L, "alice")).thenReturn(photoView(false, true, false, false)); // partage ADMIN

        mvc.perform(get("/photos/7/edit"))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/edit"))
                .andExpect(content().string(containsString("value=\"Sunset\"")))
                .andExpect(content().string(not(containsString("name=\"visibility\""))));
    }

    @Test
    void validEditSavesAndReturnsToPhoto() throws Exception {
        mvc.perform(post("/photos/7/edit").param("title", "New title").param("description", "Hello")
                        .param("visibility", "PUBLIC").with(csrf()))
                .andExpect(redirectedUrl("/photos/7"))
                .andExpect(flash().attribute("success", "Photo updated."));

        verify(photoService).update(eq(7L), any(PhotoEditForm.class), eq("alice"));
    }

    @Test
    void blankTitleInEditShowsError() throws Exception {
        when(photoService.getView(7L, "alice")).thenReturn(photoView(true, true, true, true));

        mvc.perform(post("/photos/7/edit").param("title", " ").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/edit"))
                .andExpect(content().string(containsString("Title is required.")));

        verify(photoService, never()).update(any(), any(), any());
    }

    @Test
    void deleteRedirectsToMyPhotos() throws Exception {
        mvc.perform(post("/photos/7/delete").with(csrf()))
                .andExpect(redirectedUrl("/photos"))
                .andExpect(flash().attribute("success", "Photo deleted."));

        verify(photoService).delete(7L, "alice");
    }

    @Test
    void deleteWithoutCsrfOrRightsIsForbidden() throws Exception {
        mvc.perform(post("/photos/7/delete")).andExpect(status().isForbidden()); // pas de jeton CSRF
        verify(photoService, never()).delete(any(), any());

        org.mockito.Mockito.doThrow(new AccessDeniedException("refusé")).when(photoService).delete(7L, "alice");
        mvc.perform(post("/photos/7/delete").with(csrf())).andExpect(status().isForbidden());
    }

    private static PhotoView photoView(boolean mine, boolean canEdit, boolean canChangeVisibility, boolean canDelete) {
        return new PhotoView(7L, "Sunset<b>", "A nice\nsunset", Instant.now(), Visibility.PUBLIC,
                mine ? "alice" : "bob", "IMG_1.JPG", 2_000_000L, mine, canEdit, canChangeVisibility, canDelete,
                mine ? List.of(new AlbumRef(4L, "Vacances")) : List.of());
    }

    /** Photo en mémoire (pas en base) : seul ce que le contrôleur lit compte. */
    private static Photo photo(String storageFilename, String contentType) {
        Photo photo = new Photo();
        photo.setStorageFilename(storageFilename);
        photo.setContentType(contentType);
        return photo;
    }
}
