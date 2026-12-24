package de.vornfahren;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import org.junit.jupiter.api.Test;

/** Startet die komplette Anwendung gegen PostgreSQL: Flyway-Migrationen + Hibernate-Schemavalidierung + OpenAPI. */
class SmokeIT extends AbstractIT {

    @Test
    void contextStartsAndApiDocsAreServed() throws Exception {
        String docs = getJson("/v3/api-docs");
        assertThat(docs).contains("/api/persons").contains("/api/places/search").contains("/api/trees/{id}/ancestors");
    }

    @Test
    void createTreeAndList() throws Exception {
        var id = newTree("Smoke");
        assertThat(getJson("/api/trees/" + id)).contains("Smoke");
    }
}
