package com.inforepartie.projet.domain.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "photo")
@Getter
@Setter
@NoArgsConstructor
public class Photo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    /** Affichage uniquement, jamais utilisé comme chemin. */
    @Column(name = "original_filename")
    private String originalFilename;

    /** UUID + extension, nom sur le disque. */
    @Column(name = "storage_filename", nullable = false, unique = true)
    private String storageFilename;

    /** Miniature (UUID), null si non générée. */
    @Column(name = "thumbnail_filename", unique = true)
    private String thumbnailFilename;

    /** Type MIME détecté (image/jpeg, image/png...). */
    @Column(name = "content_type", nullable = false, length = 50)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Visibility visibility = Visibility.PRIVATE;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private Utilisateur owner;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
