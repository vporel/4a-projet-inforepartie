package com.inforepartie.projet.repository;

import com.inforepartie.projet.domain.entity.Photo;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Accès à la table photo.
 * JpaRepository fournit déjà save, findById, findAll, deleteById... :
 * Spring génère l'implémentation au démarrage, on n'écrit que l'interface.
 */
public interface PhotoRepository extends JpaRepository<Photo, Long> {
}
