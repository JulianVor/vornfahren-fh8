package de.vornfahren;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.support.AbstractIT;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Family Historian hat die Datenhoheit: Das Programm darf genealogische Daten nur durch das Synchronisieren ändern.
 * Jeder neue Schreibweg muss hier bewusst eingetragen werden. Die Test-Endpunkte aus src/test zählen nicht mit.
 */
class ReadOnlyApiIT extends AbstractIT {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mapping;

    @Test
    void theApplicationOffersOnlyTheseWrites() {
        Set<String> writes = new TreeSet<>();
        mapping.getHandlerMethods().forEach((info, handler) -> {
            Class<?> controller = handler.getBeanType();
            if (!controller.getName().startsWith("de.vornfahren.")
                    || controller.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
                return;
            }
            var methods = info.getMethodsCondition().getMethods();
            assertThat(methods).as("Endpunkt ohne HTTP-Methode in %s", controller.getSimpleName()).isNotEmpty();
            for (RequestMethod method : methods) {
                if (method != RequestMethod.GET) {
                    info.getPatternValues().forEach(path -> writes.add(method + " " + path));
                }
            }
        });

        assertThat(writes).containsExactlyInAnyOrder(
                // Synchronisieren mit Family Historian
                "POST /api/fh/sync",
                "PUT /api/fh/files",
                // Plugin verbinden und trennen
                "POST /api/fh/connect",
                "POST /api/fh/connect/key",
                "POST /api/fh/connect/{code}/approve",
                "DELETE /api/fh/keys/{id}",
                "POST /api/fh/sync-file",
                // Orte zuordnen (GOV)
                "POST /api/fh/gov-takeover",
                "POST /api/gov/places/{placeId}/match",
                "POST /api/gov/places/{placeId}/apply",
                "POST /api/gov/bulk",
                "POST /api/gov/bulk/{id}/cancel",
                "POST /api/gov/unlink",
                "POST /api/gov/reclassify",
                "POST /api/gov/review/{placeId}/decision",
                "POST /api/gov/review/unlink-flagged",
                // Eigene Einstellungen zur Auswertung
                "POST /api/trees/{treeId}/surnames/decisions",
                "DELETE /api/trees/{treeId}/surnames/decisions",
                "PUT /api/trees/{id}",
                "PUT /api/trees/{id}/root-person",
                "DELETE /api/trees/{id}",
                // Bilder auf diesem Rechner finden
                "POST /api/media/link-folder",
                // Anmeldung und Zugang
                "POST /api/auth/setup",
                "POST /api/auth/login",
                "POST /api/auth/password",
                "POST /api/auth/register",
                // Nutzer (nur das erste Konto)
                "DELETE /api/users/{accountId}");
    }

    /** Ein Lesezugriff ohne Kennung wird nicht je Stammbaum geprüft; er muss selbst nach dem Konto filtern. */
    @Test
    void readsWithoutAnIdAreKnown() {
        Set<String> open = new TreeSet<>();
        mapping.getHandlerMethods().forEach((info, handler) -> {
            Class<?> controller = handler.getBeanType();
            if (!controller.getName().startsWith("de.vornfahren.")
                    || controller.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")
                    || !info.getMethodsCondition().getMethods().contains(RequestMethod.GET)) {
                return;
            }
            boolean hasId = java.util.Arrays.stream(handler.getMethodParameters()).anyMatch(p -> p.getParameterType() == java.util.UUID.class);
            if (!hasId) {
                open.addAll(info.getPatternValues());
            }
        });

        assertThat(open).containsExactlyInAnyOrder(
                // filtern nach dem Konto
                "/api/trees",
                "/api/fh/mirrors",
                "/api/auth/status",
                // nur das erste Konto (AdminOnly)
                "/api/users",
                // das Plugin selbst, für alle gleich
                "/api/fh/plugin",
                // Plugin-Verbindungen: nur die eigenen
                "/api/fh/keys",
                "/api/fh/connect/{code}",
                // das laufende Senden des eigenen Kontos
                "/api/fh/sync/progress",
                // was das eigene Projekt verknüpft (Kontoprüfung im Dienst)
                "/api/fh/files",
                // gemeinsame Daten ohne Bezug zu einem Stammbaum
                "/api/dates/parse",
                "/api/event-types",
                "/api/places/types",
                "/api/gov/status",
                "/api/gov/search",
                "/api/gov/objects/{govId}",
                "/api/gov/objects/{govId}/extent",
                "/api/gov/objects/{govId}/historical-context");
    }
}
