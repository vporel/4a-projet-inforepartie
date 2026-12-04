package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.Album;
import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.repository.AlbumRepository;
import com.inforepartie.projet.repository.PhotoRepository;
import com.inforepartie.projet.web.dto.AlbumDetail;
import com.inforepartie.projet.web.dto.AlbumForm;
import com.inforepartie.projet.web.dto.AlbumSummary;
import com.inforepartie.projet.web.dto.PhotoCard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AlbumService avec une vraie base H2. Les photos sont écrites directement en base :
 * les albums ne lisent jamais les fichiers, inutile de passer par FileStorageService.
 */
@DataJpaTest
@Import({AlbumService.class, SecurityService.class})
class AlbumServiceTest {

    @Autowired
    private AlbumService albumService;

    @Autowired
    private AlbumRepository albumRepository;

    @Autowired
    private PhotoRepository photoRepository;

    @Autowired
    private TestEntityManager em;

    private User alice;
    private User bob;

    @BeforeEach
    void createUsers() {
        alice = user("alice");
        bob = user("bob");
    }

    @Test
    void createSavesEmptyAlbumForConnectedUser() {
        Long id = albumService.create(form("  Vacances  ", "   "), "alice");

        Album album = albumRepository.findById(id).orElseThrow();
        assertThat(album.getName()).isEqualTo("Vacances"); // espaces retirés
        assertThat(album.getDescription()).isNull();        // vide -> NULL
        assertThat(album.getOwner().getId()).isEqualTo(alice.getId());
        assertThat(album.getPhotos()).isEmpty();
    }

    @Test
    void findMineListsOnlyMyAlbumsWithCountAndCover() {
        Photo old = photo(alice, "Ancienne");
        Photo recent = photo(alice, "Récente");
        Long vacances = albumService.create(form("Vacances", null), "alice");
        albumService.addPhotos(vacances, List.of(old.getId(), recent.getId()), "alice");
        albumService.create(form("Vide", null), "alice");
        albumService.create(form("Album de bob", null), "bob");
        flushAndClear();

        List<AlbumSummary> mine = albumService.findMine("alice");

        assertThat(mine).extracting(AlbumSummary::name).containsExactly("Vide", "Vacances"); // pas celui de bob
        AlbumSummary withPhotos = mine.get(1);
        assertThat(withPhotos.photoCount()).isEqualTo(2);
        assertThat(withPhotos.coverPhotoId()).isEqualTo(recent.getId()); // la plus récente en couverture
        assertThat(mine.get(0).coverPhotoId()).isNull();
    }

    @Test
    void detailShowsAlbumPhotosAndPhotosThatCanStillBeAdded() {
        Photo inside = photo(alice, "Dedans");
        Photo outside = photo(alice, "Dehors");
        photo(bob, "Photo de bob");
        Long id = albumService.create(form("Vacances", null), "alice");
        albumService.addPhotos(id, List.of(inside.getId()), "alice");
        flushAndClear();

        AlbumDetail detail = albumService.get(id, "alice");

        assertThat(detail.photos()).extracting(PhotoCard::title).containsExactly("Dedans");
        assertThat(detail.availablePhotos()).extracting(PhotoCard::title).containsExactly("Dehors"); // jamais celle de bob
    }

    @Test
    void otherUserCannotSeeOrChangeMyAlbum() {
        Long id = albumService.create(form("Privé", null), "alice");
        Photo bobPhoto = photo(bob, "Photo de bob");

        assertThatThrownBy(() -> albumService.get(id, "bob")).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> albumService.addPhotos(id, List.of(bobPhoto.getId()), "bob"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> albumService.delete(id, "bob")).isInstanceOf(AccessDeniedException.class);
        assertThat(albumRepository.existsById(id)).isTrue();
    }

    @Test
    void cannotPutSomeoneElsesPhotoInMyAlbum() {
        Long id = albumService.create(form("Vacances", null), "alice");
        Photo mine = photo(alice, "À moi");
        Photo bobPhoto = photo(bob, "Photo de bob"); // même publique, elle n'est pas à alice
        bobPhoto.setVisibility(Visibility.PUBLIC);

        assertThatThrownBy(() -> albumService.addPhotos(id, List.of(mine.getId(), bobPhoto.getId()), "alice"))
                .isInstanceOf(AccessDeniedException.class);

        flushAndClear();
        assertThat(albumService.get(id, "alice").photos()).isEmpty(); // rien n'a été ajouté, pas même la sienne
    }

    @Test
    void unknownAlbumOrPhotoIsNotFound() {
        Long id = albumService.create(form("Vacances", null), "alice");

        assertThatThrownBy(() -> albumService.get(999_999L, "alice")).isInstanceOf(AlbumNotFoundException.class);
        assertThatThrownBy(() -> albumService.addPhotos(id, List.of(999_999L), "alice"))
                .isInstanceOf(PhotoNotFoundException.class);
    }

    @Test
    void addingTheSamePhotoTwiceKeepsOneCopy() {
        Photo photo = photo(alice, "Plage");
        Long id = albumService.create(form("Vacances", null), "alice");

        assertThat(albumService.addPhotos(id, List.of(photo.getId(), photo.getId()), "alice")).isEqualTo(1);
        assertThat(albumService.addPhotos(id, List.of(photo.getId()), "alice")).isZero(); // déjà dedans
        flushAndClear();

        assertThat(albumService.get(id, "alice").photos()).hasSize(1);
    }

    @Test
    void removingAPhotoOrDeletingTheAlbumKeepsThePhoto() {
        Photo photo = photo(alice, "Plage");
        Long id = albumService.create(form("Vacances", null), "alice");
        albumService.addPhotos(id, List.of(photo.getId()), "alice");
        flushAndClear();

        albumService.removePhoto(id, photo.getId(), "alice");
        flushAndClear();
        assertThat(albumService.get(id, "alice").photos()).isEmpty();

        albumService.addPhotos(id, List.of(photo.getId()), "alice");
        flushAndClear();
        albumService.delete(id, "alice");
        flushAndClear();

        assertThat(albumRepository.existsById(id)).isFalse();
        assertThat(photoRepository.existsById(photo.getId())).isTrue(); // la photo existe toujours
    }

    // ------------------------------------------------------------------ outils

    /** Écrit en base et vide le cache JPA : la lecture suivante relit vraiment la base. */
    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private User user(String username) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        user.setPasswordHash("pas-un-vrai-hash");
        return em.persist(user);
    }

    private Photo photo(User owner, String title) {
        Photo photo = new Photo();
        photo.setTitle(title);
        photo.setStorageFilename(UUID.randomUUID() + ".png");
        photo.setContentType("image/png");
        photo.setSizeBytes(1);
        photo.setOwner(owner);
        return em.persist(photo);
    }

    private static AlbumForm form(String name, String description) {
        AlbumForm form = new AlbumForm();
        form.setName(name);
        form.setDescription(description);
        return form;
    }
}
