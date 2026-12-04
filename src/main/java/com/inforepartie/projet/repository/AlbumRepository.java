package com.inforepartie.projet.repository;

import com.inforepartie.projet.domain.entity.Album;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Accès aux tables album et album_photo (la liaison est gérée par le @ManyToMany de Album). */
public interface AlbumRepository extends JpaRepository<Album, Long> {

    /**
     * Albums d'un utilisateur, les plus récents d'abord.
     * @EntityGraph charge aussi leurs photos dans la même requête : on en a besoin pour le nombre
     * de photos et la couverture, sans une requête de plus par album (problème « N+1 »).
     */
    @EntityGraph(attributePaths = "photos")
    List<Album> findByOwnerUsernameOrderByCreatedAtDescIdDesc(String username);

    /** Les albums de cet utilisateur qui contiennent cette photo (page de la photo). */
    List<Album> findByOwnerUsernameAndPhotosIdOrderByNameAsc(String username, Long photoId);

    /** Tous les albums qui contiennent cette photo (pour l'en retirer avant de la supprimer). */
    List<Album> findByPhotosId(Long photoId);
}
