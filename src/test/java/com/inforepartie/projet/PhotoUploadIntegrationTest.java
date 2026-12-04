package com.inforepartie.projet;

import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.repository.PhotoRepository;
import com.inforepartie.projet.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test de bout en bout : toute l'application démarre, sans aucun mock.
 * Requête HTTP simulée -> sécurité -> contrôleur -> service -> disque + base H2.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional // base remise à zéro après chaque test
class PhotoUploadIntegrationTest {

    @TempDir
    static Path storageDir;

    @DynamicPropertySource
    static void storageLocation(DynamicPropertyRegistry registry) {
        registry.add("app.storage.location", () -> storageDir.toString());
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PhotoRepository photoRepository;

    @BeforeEach
    void createUsers() {
        saveUser("alice");
        saveUser("bob");
    }

    @Test
    void uploadedPhotoCanBeViewedByItsOwnerOnly() throws Exception {
        byte[] png = png();

        // 1. alice envoie une photo privée
        mvc.perform(multipart("/photos").file(new MockMultipartFile("file", "plage.png", "image/png", png))
                        .param("title", "Plage").param("visibility", "PRIVATE")
                        .with(user("alice")).with(csrf()))
                .andExpect(redirectedUrl("/photos"));

        assertThat(photoRepository.findAll()).hasSize(1);
        Photo photo = photoRepository.findAll().get(0);

        // 2. la photo apparaît dans la galerie d'alice, pas dans celle de bob
        mvc.perform(get("/photos").with(user("alice")))
                .andExpect(content().string(containsString("/photos/" + photo.getId() + "/thumbnail")));
        mvc.perform(get("/photos").with(user("bob")))
                .andExpect(content().string(not(containsString("/photos/" + photo.getId() + "/thumbnail"))));

        // 2 bis. photo privée : absente de la galerie publique
        mvc.perform(get("/photos/public").with(user("bob")))
                .andExpect(content().string(not(containsString("/photos/" + photo.getId() + "/thumbnail"))));

        // 3. alice récupère exactement les octets envoyés
        mvc.perform(get("/photos/{id}/image", photo.getId()).with(user("alice")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(png));

        // 4. la miniature est une vraie image de 300 pixels de large
        byte[] thumbnail = mvc.perform(get("/photos/{id}/thumbnail", photo.getId()).with(user("alice")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(ImageIO.read(new ByteArrayInputStream(thumbnail)).getWidth()).isEqualTo(300);

        // 5. bob est connecté, mais ce n'est pas sa photo : ni l'image, ni la miniature
        mvc.perform(get("/photos/{id}/image", photo.getId()).with(user("bob")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/photos/{id}/thumbnail", photo.getId()).with(user("bob")))
                .andExpect(status().isForbidden());
    }

    @Test
    void fakeImageIsRefusedAndNothingIsSaved() throws Exception {
        // Extension et Content-Type mentent : le contenu est du HTML
        MockMultipartFile fake = new MockMultipartFile("file", "photo.png", "image/png",
                "<html><script>alert(1)</script></html>".getBytes());

        mvc.perform(multipart("/photos").file(fake)
                        .param("title", "Piège").param("visibility", "PUBLIC")
                        .with(user("alice")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "file"));

        assertThat(photoRepository.count()).isZero();
    }

    // ------------------------------------------------------------------ outils

    private void saveUser(String username) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        user.setPasswordHash("pas-un-vrai-hash");
        userRepository.save(user);
    }

    private static byte[] png() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }
}
