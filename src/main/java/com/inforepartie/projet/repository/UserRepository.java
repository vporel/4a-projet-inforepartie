package com.inforepartie.projet.repository;

import com.inforepartie.projet.domain.entity.Utilisateur;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Accès à la table utilisateur.
 * Spring génère le SQL à partir du nom de la méthode :
 * findByUsername -> SELECT ... FROM utilisateur WHERE username = ?
 */
public interface UserRepository extends JpaRepository<Utilisateur, Long> {

    /** Optional : l'utilisateur peut ne pas exister, on oblige l'appelant à gérer ce cas. */
    Optional<Utilisateur> findByUsername(String username);
}
