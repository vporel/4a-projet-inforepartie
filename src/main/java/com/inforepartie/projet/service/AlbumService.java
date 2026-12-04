package com.inforepartie.projet.service;

import com.inforepartie.projet.domain.entity.Album;
import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.User;
import com.inforepartie.projet.repository.AlbumRepository;
import com.inforepartie.projet.repository.PhotoRepository;
import com.inforepartie.projet.repository.UserRepository;
import com.inforepartie.projet.web.dto.AlbumDetail;
import com.inforepartie.projet.web.dto.AlbumForm;
import com.inforepartie.projet.web.dto.AlbumSummary;
import com.inforepartie.projet.web.dto.PhotoCard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Règles métier des albums. Les entités restent dans cette couche : le contrôleur ne reçoit que des DTO
 * (AlbumSummary, AlbumDetail, PhotoCard), construits ici, dans la transaction.
 * Un album ne change jamais les droits de ses photos (sujet, §5.3 règle 6) : il ne fait que les regrouper.
 */
@Service
public class AlbumService {

    /** Plus récente d'abord. Les id augmentent à chaque envoi : trier par id suit l'ordre d'envoi. */
    private static final Comparator<Photo> NEWEST_FIRST = Comparator.comparing(Photo::getId).reversed();

    private final AlbumRepository albumRepository;
    private final PhotoRepository photoRepository;
    private final UserRepository userRepository;
    private final SecurityService security;

    public AlbumService(AlbumRepository albumRepository, PhotoRepository photoRepository,
                        UserRepository userRepository, SecurityService security) {
        this.albumRepository = albumRepository;
        this.photoRepository = photoRepository;
        this.userRepository = userRepository;
        this.security = security;
    }

    /** Les albums de l'utilisateur connecté, avec le nombre de photos et la couverture. */
    @Transactional(readOnly = true)
    public List<AlbumSummary> findMine(String username) {
        return albumRepository.findByOwnerUsernameOrderByCreatedAtDescIdDesc(username).stream()
                .map(album -> new AlbumSummary(album.getId(), album.getName(), album.getDescription(),
                        album.getPhotos().size(),
                        album.getPhotos().stream().min(NEWEST_FIRST).map(Photo::getId).orElse(null)))
                .toList();
    }

    /** Crée un album vide pour l'utilisateur connecté et renvoie son identifiant. */
    @Transactional
    public Long create(AlbumForm form, String username) {
        User owner = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalStateException("Logged-in user not found."));
        Album album = new Album();
        album.setName(form.getName().strip());
        album.setDescription(form.getDescription() == null || form.getDescription().isBlank()
                ? null : form.getDescription().strip());
        album.setOwner(owner);
        return albumRepository.save(album).getId();
    }

    /** Page d'un album : ses photos, et celles du propriétaire qu'on peut encore y ajouter. */
    @Transactional(readOnly = true)
    public AlbumDetail get(Long albumId, String username) {
        Album album = findOwned(albumId, username);
        Set<Long> inAlbum = new HashSet<>();
        album.getPhotos().forEach(photo -> inAlbum.add(photo.getId()));

        List<PhotoCard> photos = album.getPhotos().stream().sorted(NEWEST_FIRST).map(AlbumService::toCard).toList();
        List<PhotoCard> available = photoRepository.findByOwnerUsernameOrderByCreatedAtDescIdDesc(username).stream()
                .filter(photo -> !inAlbum.contains(photo.getId()))
                .map(AlbumService::toCard)
                .toList();
        return new AlbumDetail(album.getId(), album.getName(), album.getDescription(), photos, available);
    }

    /**
     * Range des photos dans l'album. Chaque photo est vérifiée : un identifiant ajouté à la main
     * dans la requête (photo de quelqu'un d'autre) est refusé, et rien n'est ajouté.
     *
     * @return le nombre de photos réellement ajoutées (0 si elles y étaient déjà)
     */
    @Transactional
    public int addPhotos(Long albumId, Collection<Long> photoIds, String username) {
        Album album = findOwned(albumId, username);
        Set<Long> ids = new HashSet<>(photoIds); // doublons retirés
        List<Photo> photos = photoRepository.findAllById(ids);
        if (photos.size() != ids.size()) {
            Set<Long> found = new HashSet<>();
            photos.forEach(photo -> found.add(photo.getId()));
            throw new PhotoNotFoundException(ids.stream().filter(id -> !found.contains(id)).findFirst().orElse(null));
        }
        photos.forEach(photo -> security.checkPhotoOwner(photo, username)); // tout est vérifié AVANT d'ajouter
        int before = album.getPhotos().size();
        album.getPhotos().addAll(photos); // Set : une photo déjà présente n'est pas ajoutée deux fois
        return album.getPhotos().size() - before;
    }

    /** Retire une photo de l'album. La photo elle-même n'est pas supprimée. */
    @Transactional
    public void removePhoto(Long albumId, Long photoId, String username) {
        Album album = findOwned(albumId, username);
        album.getPhotos().removeIf(photo -> photo.getId().equals(photoId));
    }

    /** Supprime l'album et ses liens (album_photo), jamais les photos. */
    @Transactional
    public void delete(Long albumId, String username) {
        albumRepository.delete(findOwned(albumId, username));
    }

    /** Charge l'album et vérifie qu'il appartient à l'utilisateur : 404 s'il n'existe pas, 403 sinon. */
    private Album findOwned(Long albumId, String username) {
        Album album = albumRepository.findById(albumId).orElseThrow(() -> new AlbumNotFoundException(albumId));
        security.checkAlbumOwner(album, username);
        return album;
    }

    private static PhotoCard toCard(Photo photo) {
        return new PhotoCard(photo.getId(), photo.getTitle(), photo.getCreatedAt(), photo.getVisibility());
    }
}
