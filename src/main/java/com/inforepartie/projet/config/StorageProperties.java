package com.inforepartie.projet.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Propriétés « app.storage.* » de application.properties.
 * Exemple : app.storage.location=./uploads (ou /data/photos dans Docker).
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(@DefaultValue("./uploads") String location) {
}
