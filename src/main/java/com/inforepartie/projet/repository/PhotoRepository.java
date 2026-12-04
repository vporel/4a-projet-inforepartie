package com.inforepartie.projet.repository;

import com.inforepartie.projet.domain.entity.Photo;
import com.inforepartie.projet.domain.entity.Visibility;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Accès à la table photo.
 * JpaRepository fournit déjà save, findById, findAll, deleteById... :
 * Spring génère l'implémentation au démarrage, on n'écrit que l'interface.
 */
public interface PhotoRepository extends JpaRepository<Photo, Long> {

    /**
     * Photos d'un utilisateur, les plus récentes d'abord, page par page.
     * Requête générée à partir du nom : OwnerUsername = jointure sur photo.owner -> utilisateur.username.
     * IdDesc départage deux photos envoyées dans la même seconde (sinon l'ordre change d'une page à l'autre).
     * Page : le contenu de la page + le nombre total (2e requête COUNT) pour les boutons Précédent / Suivant.
     */
    Page<Photo> findByOwnerUsernameOrderByCreatedAtDescIdDesc(String username, Pageable pageable);

    /**
     * Photos d'une visibilité donnée (PUBLIC pour la galerie publique), de tous les utilisateurs.
     * @EntityGraph : charge le propriétaire DANS la même requête (JOIN). Sans lui, afficher le nom
     * du propriétaire de 12 photos ferait 12 requêtes de plus (problème « N+1 »).
     */
    @EntityGraph(attributePaths = "owner")
    Page<Photo> findByVisibilityOrderByCreatedAtDescIdDesc(Visibility visibility, Pageable pageable);

    /** Toutes les photos d'un utilisateur, sans pagination (choix des photos à ranger dans un album). */
    List<Photo> findByOwnerUsernameOrderByCreatedAtDescIdDesc(String username);
}
