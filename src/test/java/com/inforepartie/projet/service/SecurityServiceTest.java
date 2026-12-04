package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.PermissionLevel;
import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.Share;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.domain.entity.Visibility;
import com.inforepartie.projet.repository.ShareRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Le tableau « Qui peut faire quoi sur une photo » (sujet, §5.3), case par case.
 * Test unitaire : pas de Spring ni de base, la table partage est simulée par Mockito.
 */
class SecurityServiceTest {

    private final ShareRepository shares = mock(ShareRepository.class);
    private final SecurityService security = new SecurityService(shares);

    /** Chaque ligne = une ligne du tableau du sujet, dans le même ordre de colonnes. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            // action,           owner, READ,  COMMENT, ADMIN, other user + PUBLIC photo
            "VIEW,               true,  true,  true,    true,  true",
            "COMMENT,            true,  false, true,    true,  false",
            "EDIT,               true,  false, false,   true,  false",
            "MANAGE_SHARES,      true,  false, false,   true,  false",
            "CHANGE_VISIBILITY,  true,  false, false,   false, false",
            "DELETE,             true,  false, false,   false, false"
    })
    void followsTheRightsTable(PhotoAction action, boolean owner, boolean read, boolean comment,
                               boolean admin, boolean publicPhoto) {
        Photo privatePhoto = photo(Visibility.PRIVATE);
        sharedWith(privatePhoto, "reader", PermissionLevel.READ);
        sharedWith(privatePhoto, "commenter", PermissionLevel.COMMENT);
        sharedWith(privatePhoto, "manager", PermissionLevel.ADMIN);

        assertThat(security.can(action, privatePhoto, "alice")).as("owner").isEqualTo(owner);
        assertThat(security.can(action, privatePhoto, "reader")).as("shared READ").isEqualTo(read);
        assertThat(security.can(action, privatePhoto, "commenter")).as("shared COMMENT").isEqualTo(comment);
        assertThat(security.can(action, privatePhoto, "manager")).as("shared ADMIN").isEqualTo(admin);
        assertThat(security.can(action, photo(Visibility.PUBLIC), "bob")).as("other, PUBLIC").isEqualTo(publicPhoto);
    }

    @Test
    void privatePhotoNotSharedIsClosedToOthers() {
        Photo photo = photo(Visibility.PRIVATE);

        for (PhotoAction action : PhotoAction.values()) {
            assertThat(security.can(action, photo, "bob")).as(action.name()).isFalse();
        }
        assertThatThrownBy(() -> security.check(PhotoAction.VIEW, photo, "bob"))
                .isInstanceOf(AccessDeniedException.class); // -> 403
    }

    // ------------------------------------------------------------------ outils

    private static Photo photo(Visibility visibility) {
        User alice = new User();
        alice.setUsername("alice");
        Photo photo = new Photo();
        photo.setId(1L);
        photo.setOwner(alice);
        photo.setVisibility(visibility);
        return photo;
    }

    private void sharedWith(Photo photo, String username, PermissionLevel level) {
        Share share = new Share();
        share.setPermissionLevel(level);
        when(shares.findByPhotoIdAndUserUsername(photo.getId(), username)).thenReturn(Optional.of(share));
    }
}
