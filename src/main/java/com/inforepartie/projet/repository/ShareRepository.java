package com.inforepartie.projet.repository;

import com.inforepartie.projet.domain.entity.Share;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** Accès à la table partage (un partage au plus par couple photo / utilisateur). */
public interface ShareRepository extends JpaRepository<Share, Long> {

    /** Le partage de cette photo avec cet utilisateur, s'il existe (niveau READ, COMMENT ou ADMIN). */
    Optional<Share> findByPhotoIdAndUserUsername(Long photoId, String username);

    /** Supprime tous les partages d'une photo (avant de supprimer la photo). */
    void deleteByPhotoId(Long photoId);
}
