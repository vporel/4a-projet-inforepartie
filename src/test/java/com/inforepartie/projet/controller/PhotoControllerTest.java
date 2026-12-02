package com.inforepartie.projet.controller;

import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.Utilisateur;
import com.inforepartie.projet.repository.UserRepository;
import com.inforepartie.projet.service.FileStorageService;
import com.inforepartie.projet.service.PhotoNotFoundException;
import com.inforepartie.projet.service.PhotoService;
import com.inforepartie.projet.service.StorageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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

    private final Utilisateur alice = new Utilisateur();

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
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void validUploadRedirectsWithMessage() throws Exception {
        mvc.perform(multipart("/photos").file(file)
                        .param("title", "Vacances").param("visibility", "PUBLIC")
                        .with(csrf()))
                .andExpect(redirectedUrl("/photos/new"))
                .andExpect(flash().attribute("success", "Photo envoyée."));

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
                .andExpect(content().string(containsString("Le titre est obligatoire.")));

        verify(photoService, never()).upload(any(), any());
    }

    @Test
    void refusedFileShowsMessageUnderFileField() throws Exception {
        when(photoService.upload(any(), any()))
                .thenThrow(new StorageException("Format refusé : seuls JPEG, PNG, GIF et WebP sont acceptés."));

        mvc.perform(multipart("/photos").file(file)
                        .param("title", "Vacances").param("visibility", "PUBLIC")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("photos/upload"))
                .andExpect(model().attributeHasFieldErrors("form", "file"))
                .andExpect(content().string(containsString("Format refusé")));
    }

    @Test
    @WithAnonymousUser // personne n'est connecté
    void anonymousUserCannotUpload() throws Exception {
        mvc.perform(multipart("/photos").file(file)
                        .param("title", "Vacances").param("visibility", "PUBLIC")
                        .with(csrf()))
                // 401 avec la config de sécurité par défaut, 302 vers /login avec formLogin (config de vporel)
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(401, 302));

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

    /** Photo en mémoire (pas en base) : seul ce que le contrôleur lit compte. */
    private static Photo photo(String storageFilename, String contentType) {
        Photo photo = new Photo();
        photo.setStorageFilename(storageFilename);
        photo.setContentType(contentType);
        return photo;
    }
}
