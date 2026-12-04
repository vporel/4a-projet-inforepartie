package com.inforepartie.projet.service;

import com.inforepartie.projet.config.StorageProperties;
import com.inforepartie.projet.domain.entity.Album;
import com.inforepartie.projet.domain.entity.PermissionLevel;
import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.Share;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.web.dto.PhotoEditForm;
import com.inforepartie.projet.web.dto.PhotoUploadForm;
import com.inforepartie.projet.web.dto.PhotoView;
import com.inforepartie.projet.repository.AlbumRepository;
import com.inforepartie.projet.repository.ShareRepository;
import com.inforepartie.projet.repository.PhotoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.transaction.TestTransaction;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Test d'intégration de PhotoService : vraie base (H2 en mémoire) + vrai dossier (temporaire).
 * @DataJpaTest ne démarre que la partie JPA ; on ajoute nos deux services avec @Import.
 * Chaque test tourne dans une transaction annulée à la fin : la base repart vide.
 */
@DataJpaTest
@Import({PhotoService.class, FileStorageService.class, SecurityService.class})
@EnableConfigurationProperties(StorageProperties.class)
class PhotoServiceTest {

    /** static : le dossier doit exister avant le démarrage de Spring (partagé par les tests). */
    @TempDir
    static Path storageDir;

    /** Remplace app.storage.location par le dossier temporaire. */
    @DynamicPropertySource
    static void storageLocation(DynamicPropertyRegistry registry) {
        registry.add("app.storage.location", () -> storageDir.toString());
    }

    @Autowired
    private PhotoService photoService;

    @Autowired
    private PhotoRepository photoRepository;

    @Autowired
    private AlbumRepository albumRepository;

    @Autowired
    private ShareRepository shareRepository;

    /** Écrit directement en base (en attendant le UserRepository de vporel). */
    @Autowired
    private TestEntityManager em;

    private User alice;

    @BeforeEach
    void createOwner() {
        alice = user("alice");
        user("bob"); // un autre utilisateur, qui n'est pas propriétaire
    }

    @Test
    void uploadSavesPhotoRowAndFiles() throws IOException {
        PhotoUploadForm form = form("  Vacances  ", png(), "C:\\Users\\alice\\plage.png");

        Photo saved = photoService.upload(form, alice);

        Photo inDb = photoRepository.findById(saved.getId()).orElseThrow();
        assertThat(inDb.getTitle()).isEqualTo("Vacances");              // espaces retirés
        assertThat(inDb.getDescription()).isNull();                     // vide -> NULL
        assertThat(inDb.getOriginalFilename()).isEqualTo("plage.png");  // chemin retiré
        assertThat(inDb.getContentType()).isEqualTo("image/png");
        assertThat(inDb.getVisibility()).isEqualTo(Visibility.PRIVATE);
        assertThat(inDb.getOwner().getId()).isEqualTo(alice.getId());
        assertThat(storageDir.resolve(inDb.getStorageFilename())).exists();
        assertThat(storageDir.resolve(inDb.getThumbnailFilename())).exists();
    }

    @Test
    void databaseErrorDeletesWrittenFiles() throws IOException {
        // 101 caractères : la colonne title est VARCHAR(100). En vrai, @Valid l'aurait refusé avant ;
        // ici on appelle le service directement pour provoquer une erreur SQL.
        PhotoUploadForm form = form("x".repeat(101), png(), "a.png");
        List<Path> filesBefore = listFiles();

        assertThatThrownBy(() -> photoService.upload(form, alice))
                .isInstanceOf(RuntimeException.class);

        assertThat(listFiles()).isEqualTo(filesBefore); // ni image ni miniature orpheline
    }

    @Test
    void invalidFileSavesNothing() {
        PhotoUploadForm form = form("Faux", "je suis du texte".getBytes(), "photo.jpg");

        assertThatThrownBy(() -> photoService.upload(form, alice))
                .isInstanceOf(StorageException.class);

        assertThat(photoRepository.count()).isZero();
    }

    @Test
    void ownerCanViewPrivatePhoto() throws IOException {
        Photo photo = photoService.upload(form("Privée", png(), "a.png"), alice); // PRIVATE par défaut

        assertThat(photoService.findViewable(photo.getId(), "alice")).isSameAs(photo);
    }

    @Test
    void otherUserCanViewPublicPhoto() throws IOException {
        PhotoUploadForm form = form("Publique", png(), "a.png");
        form.setVisibility(Visibility.PUBLIC);
        Photo photo = photoService.upload(form, alice);

        assertThat(photoService.findViewable(photo.getId(), "bob")).isSameAs(photo);
    }

    @Test
    void otherUserCannotViewPrivatePhoto() throws IOException {
        Photo photo = photoService.upload(form("Privée", png(), "a.png"), alice);

        assertThatThrownBy(() -> photoService.findViewable(photo.getId(), "bob"))
                .isInstanceOf(AccessDeniedException.class); // -> 403
    }

    @Test
    void unknownPhotoIsNotFound() {
        assertThatThrownBy(() -> photoService.findViewable(999_999L, "alice"))
                .isInstanceOf(PhotoNotFoundException.class); // -> 404
    }

    @Test
    void findMineReturnsOnlyMyPhotosNewestFirst() throws IOException {
        Photo first = photoService.upload(form("Première", png(), "a.png"), alice);
        Photo second = photoService.upload(form("Deuxième", png(), "b.png"), alice);
        photoService.upload(form("Celle de bob", png(), "c.png"), em.find(User.class, bobId()));

        Page<Photo> mine = photoService.findMine("alice", 0);

        assertThat(mine.getContent()).containsExactly(second, first); // la plus récente d'abord, pas celle de bob
        assertThat(mine.getTotalElements()).isEqualTo(2);
    }

    @Test
    void findMineIsSplitIntoPagesOf12() throws IOException {
        for (int i = 0; i < 13; i++) {
            photoService.upload(form("Photo " + i, png(), "a.png"), alice);
        }

        Page<Photo> page1 = photoService.findMine("alice", 0);
        Page<Photo> page2 = photoService.findMine("alice", 1);

        assertThat(page1.getContent()).hasSize(12);
        assertThat(page2.getContent()).extracting(Photo::getTitle).containsExactly("Photo 0"); // la plus ancienne
        assertThat(page1.getTotalPages()).isEqualTo(2);
        assertThat(photoService.findMine("alice", -5).getNumber()).isZero(); // page négative -> première page
    }

    @Test
    void findPublicReturnsPublicPhotosOfEveryone() throws IOException {
        PhotoUploadForm publicForm = form("Publique d'alice", png(), "a.png");
        publicForm.setVisibility(Visibility.PUBLIC);
        Photo alicePublic = photoService.upload(publicForm, alice);
        photoService.upload(form("Privée d'alice", png(), "b.png"), alice);
        PhotoUploadForm bobForm = form("Publique de bob", png(), "c.png");
        bobForm.setVisibility(Visibility.PUBLIC);
        Photo bobPublic = photoService.upload(bobForm, em.find(User.class, bobId()));

        Page<Photo> page = photoService.findPublic(0);

        assertThat(page.getContent()).containsExactly(bobPublic, alicePublic); // jamais la photo privée
    }

    @Test
    void sharedUserCanViewPrivatePhoto() throws IOException {
        Photo photo = photoService.upload(form("Privée", png(), "a.png"), alice);
        share(photo, "bob", PermissionLevel.READ);

        assertThat(photoService.findViewable(photo.getId(), "bob")).isSameAs(photo); // plus de 403 grâce au partage
    }

    @Test
    void viewTellsWhichButtonsToShow() throws IOException {
        Photo photo = photoService.upload(form("Plage", png(), "a.png"), alice);
        share(photo, "bob", PermissionLevel.ADMIN);

        PhotoView forAlice = photoService.getView(photo.getId(), "alice");
        PhotoView forBob = photoService.getView(photo.getId(), "bob");

        assertThat(forAlice.mine()).isTrue();
        assertThat(forAlice.canEdit()).isTrue();
        assertThat(forAlice.canDelete()).isTrue();
        assertThat(forBob.mine()).isFalse();
        assertThat(forBob.canEdit()).isTrue();               // partage ADMIN : peut modifier...
        assertThat(forBob.canChangeVisibility()).isFalse();  // ...mais pas la visibilité
        assertThat(forBob.canDelete()).isFalse();            // ...ni supprimer
    }

    @Test
    void ownerEditsTitleDescriptionAndVisibility() throws IOException {
        Photo photo = photoService.upload(form("Ancien", png(), "a.png"), alice);

        photoService.update(photo.getId(), edit("  Nouveau  ", "Une plage\nen été", Visibility.PUBLIC), "alice");

        Photo inDb = photoRepository.findById(photo.getId()).orElseThrow();
        assertThat(inDb.getTitle()).isEqualTo("Nouveau");
        assertThat(inDb.getDescription()).isEqualTo("Une plage\nen été");
        assertThat(inDb.getVisibility()).isEqualTo(Visibility.PUBLIC);
    }

    @Test
    void sharedAdminCanEditTextButNotVisibility() throws IOException {
        Photo photo = photoService.upload(form("Ancien", png(), "a.png"), alice);
        share(photo, "bob", PermissionLevel.ADMIN);

        photoService.update(photo.getId(), edit("Titre de bob", null, null), "bob"); // pas de visibilité : OK
        assertThat(photo.getTitle()).isEqualTo("Titre de bob");

        // Visibilité envoyée à la main : refusée, et rien n'est modifié
        assertThatThrownBy(() -> photoService.update(photo.getId(), edit("Autre", null, Visibility.PUBLIC), "bob"))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(photo.getTitle()).isEqualTo("Titre de bob");
        assertThat(photo.getVisibility()).isEqualTo(Visibility.PRIVATE);
    }

    @Test
    void readOrPublicViewerCannotEdit() throws IOException {
        PhotoUploadForm publicForm = form("Publique", png(), "a.png");
        publicForm.setVisibility(Visibility.PUBLIC);
        Photo photo = photoService.upload(publicForm, alice);

        assertThatThrownBy(() -> photoService.update(photo.getId(), edit("Piraté", null, null), "bob"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> photoService.editForm(photo.getId(), "bob"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void onlyOwnerCanDelete() throws IOException {
        Photo photo = photoService.upload(form("Plage", png(), "a.png"), alice);
        share(photo, "bob", PermissionLevel.ADMIN); // même un partage ADMIN ne peut pas supprimer

        assertThatThrownBy(() -> photoService.delete(photo.getId(), "bob")).isInstanceOf(AccessDeniedException.class);
        assertThat(photoRepository.existsById(photo.getId())).isTrue();
    }

    @Test
    void deleteRemovesRowLinksAndFilesAfterCommit() throws IOException {
        try {
            Photo photo = photoService.upload(form("Plage", png(), "a.png"), alice);
            Album album = new Album();
            album.setName("Vacances");
            album.setOwner(alice);
            album.getPhotos().add(photo);
            em.persist(album);
            share(photo, "bob", PermissionLevel.READ);
            Path original = storageDir.resolve(photo.getStorageFilename());
            Path thumbnail = storageDir.resolve(photo.getThumbnailFilename());
            TestTransaction.flagForCommit(); // on valide pour de vrai : les fichiers ne partent qu'après un commit
            TestTransaction.end();

            TestTransaction.start();
            photoService.delete(photo.getId(), "alice");
            assertThat(original).exists(); // pas encore : la transaction n'est pas validée
            TestTransaction.flagForCommit();
            TestTransaction.end();

            assertThat(original).doesNotExist();
            assertThat(thumbnail).doesNotExist();
            TestTransaction.start();
            assertThat(photoRepository.existsById(photo.getId())).isFalse();
            assertThat(shareRepository.count()).isZero();
            assertThat(albumRepository.findById(album.getId()).orElseThrow().getPhotos()).isEmpty(); // album gardé, vide
        } finally {
            // Ces données ont été validées : le rollback automatique ne les enlèvera pas, on fait le ménage
            if (!TestTransaction.isActive()) {
                TestTransaction.start();
            }
            albumRepository.deleteAll();
            shareRepository.deleteAll();
            photoRepository.deleteAll();
            em.flush(); // ces DELETE d'abord, sinon les utilisateurs sont encore référencés
            em.getEntityManager().createQuery("delete from User").executeUpdate();
            TestTransaction.flagForCommit();
            TestTransaction.end();
            TestTransaction.start(); // JUnit/Spring attend une transaction ouverte à la fin du test
        }
    }

    @Test
    void deleteRolledBackKeepsFiles() throws IOException {
        Photo photo = photoService.upload(form("Plage", png(), "a.png"), alice);
        Path original = storageDir.resolve(photo.getStorageFilename());

        photoService.delete(photo.getId(), "alice");
        TestTransaction.flagForRollback(); // la base annule : la photo existe toujours...
        TestTransaction.end();

        assertThat(original).exists(); // ...et son image aussi (pas de photo cassée)
        TestTransaction.start();
    }

    // ------------------------------------------------------------------ outils

    private Long bobId() {
        return em.getEntityManager()
                .createQuery("select u.id from User u where u.username = 'bob'", Long.class)
                .getSingleResult();
    }

    private void share(Photo photo, String username, PermissionLevel level) {
        Share share = new Share();
        share.setPhoto(photo);
        share.setUser(em.getEntityManager()
                .createQuery("select u from User u where u.username = :u", User.class)
                .setParameter("u", username).getSingleResult());
        share.setPermissionLevel(level);
        em.persist(share);
    }

    private static PhotoEditForm edit(String title, String description, Visibility visibility) {
        PhotoEditForm form = new PhotoEditForm();
        form.setTitle(title);
        form.setDescription(description);
        form.setVisibility(visibility);
        return form;
    }

    /** Crée un utilisateur en base. */
    private User user(String username) {
        User user = new User();
        user.setUsername(username);
        user.setEmail(username + "@example.com");
        user.setPasswordHash("pas-un-vrai-hash");
        return em.persist(user);
    }

    private static PhotoUploadForm form(String title, byte[] content, String originalName) {
        PhotoUploadForm form = new PhotoUploadForm();
        form.setTitle(title);
        form.setDescription("   ");
        form.setFile(new MockMultipartFile("file", originalName, "image/png", content));
        return form;
    }

    private static byte[] png() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private static List<Path> listFiles() throws IOException {
        try (var files = Files.list(storageDir)) {
            return files.sorted().toList();
        }
    }
}
