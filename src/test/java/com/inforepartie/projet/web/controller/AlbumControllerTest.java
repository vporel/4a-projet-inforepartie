package com.inforepartie.projet.web.controller;

import com.inforepartie.projet.config.SecurityConfig;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.service.AlbumNotFoundException;
import com.inforepartie.projet.service.AlbumService;
import com.inforepartie.projet.web.dto.AlbumDetail;
import com.inforepartie.projet.web.dto.AlbumSummary;
import com.inforepartie.projet.web.dto.PhotoCard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** Couche web des albums seule ; AlbumService est simulé (Mockito). */
@WebMvcTest(AlbumController.class)
@Import(SecurityConfig.class)
@WithMockUser("alice")
class AlbumControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AlbumService albumService;

    @Test
    void listShowsMyAlbumsAndCreateForm() throws Exception {
        when(albumService.findMine("alice")).thenReturn(List.of(
                new AlbumSummary(4L, "<b>Vacances</b>", null, 2, 9L),
                new AlbumSummary(5L, "Vide", null, 0, null)));

        mvc.perform(get("/albums"))
                .andExpect(status().isOk())
                .andExpect(view().name("albums/list"))
                .andExpect(content().string(containsString("href=\"/albums/4\"")))
                .andExpect(content().string(containsString("src=\"/photos/9/thumbnail\""))) // couverture
                .andExpect(content().string(containsString("2 photos")))
                .andExpect(content().string(containsString("0 photos")))
                .andExpect(content().string(containsString("&lt;b&gt;Vacances&lt;/b&gt;"))) // nom échappé
                .andExpect(content().string(matchesPattern("(?s).*action=\"/albums\" method=\"post\"[^>]*><input type=\"hidden\" name=\"_csrf\".*")));
    }

    @Test
    void validAlbumIsCreatedAndOpened() throws Exception {
        when(albumService.create(any(), eq("alice"))).thenReturn(7L);

        mvc.perform(post("/albums").param("name", "Vacances").with(csrf()))
                .andExpect(redirectedUrl("/albums/7"))
                .andExpect(flash().attributeExists("success"));
    }

    @Test
    void blankNameShowsListAgainWithError() throws Exception {
        mvc.perform(post("/albums").param("name", "  ").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("albums/list"))
                .andExpect(model().attributeHasFieldErrors("form", "name"))
                .andExpect(content().string(containsString("Name is required.")));

        verify(albumService, never()).create(any(), anyString());
    }

    @Test
    void createWithoutCsrfIsForbidden() throws Exception {
        mvc.perform(post("/albums").param("name", "Vacances"))
                .andExpect(status().isForbidden());

        verify(albumService, never()).create(any(), anyString());
    }

    @Test
    void detailShowsPhotosAndPhotosToAdd() throws Exception {
        PhotoCard inside = new PhotoCard(1L, "Plage", Instant.now(), Visibility.PRIVATE);
        PhotoCard outside = new PhotoCard(2L, "Montagne", Instant.now(), Visibility.PUBLIC);
        when(albumService.get(4L, "alice"))
                .thenReturn(new AlbumDetail(4L, "Vacances", "Été 2026", List.of(inside), List.of(outside)));

        mvc.perform(get("/albums/4"))
                .andExpect(status().isOk())
                .andExpect(view().name("albums/detail"))
                .andExpect(content().string(containsString("Été 2026")))
                .andExpect(content().string(containsString("action=\"/albums/4/photos/1/remove\"")))
                .andExpect(content().string(containsString("name=\"photoIds\" value=\"2\"")))
                .andExpect(content().string(not(containsString("name=\"photoIds\" value=\"1\"")))); // déjà dedans
    }

    @Test
    void checkedPhotosAreAdded() throws Exception {
        mvc.perform(post("/albums/4/photos").param("photoIds", "2", "3").with(csrf()))
                .andExpect(redirectedUrl("/albums/4"))
                .andExpect(flash().attribute("success", "Photos added."));

        verify(albumService).addPhotos(4L, List.of(2L, 3L), "alice");
    }

    @Test
    void noCheckedPhotoShowsMessage() throws Exception {
        mvc.perform(post("/albums/4/photos").with(csrf()))
                .andExpect(redirectedUrl("/albums/4"))
                .andExpect(flash().attribute("error", "Select at least one photo."));

        verify(albumService, never()).addPhotos(any(), any(), anyString());
    }

    @Test
    void removeAndDeleteRedirect() throws Exception {
        mvc.perform(post("/albums/4/photos/1/remove").with(csrf())).andExpect(redirectedUrl("/albums/4"));
        mvc.perform(post("/albums/4/delete").with(csrf())).andExpect(redirectedUrl("/albums"));

        verify(albumService).removePhoto(4L, 1L, "alice");
        verify(albumService).delete(4L, "alice");
    }

    @Test
    void albumOfSomeoneElseIsForbidden() throws Exception {
        when(albumService.get(4L, "alice")).thenThrow(new AccessDeniedException("refusé"));

        mvc.perform(get("/albums/4")).andExpect(status().isForbidden());
    }

    @Test
    void unknownAlbumIsNotFound() throws Exception {
        when(albumService.get(999L, "alice")).thenThrow(new AlbumNotFoundException(999L));

        mvc.perform(get("/albums/999")).andExpect(status().isNotFound());
    }

    @Test
    @WithAnonymousUser
    void anonymousUserIsSentToLogin() throws Exception {
        mvc.perform(get("/albums")).andExpect(redirectedUrl("/login"));
    }
}
