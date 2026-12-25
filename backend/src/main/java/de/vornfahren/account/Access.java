package de.vornfahren.account;

import de.vornfahren.common.web.NotFoundException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Wer ist angemeldet, welche Stammbaeume gehoeren ihm, und zu welchem Stammbaum gehoert eine Kennung? */
@Component
public class Access {

    /** Jede Tabelle, deren Kennungen in einer Anfrage vorkommen koennen. Fehlt eine, wird die Kennung abgewiesen. */
    private static final String TREE_OF = """
            SELECT id, id AS tree_id FROM trees WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM persons WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM families WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM places WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM sources WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM events WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM media WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM citations WHERE id IN (:ids)
            UNION ALL SELECT id, tree_id FROM gedcom_imports WHERE id IN (:ids)
            UNION ALL SELECT n.id, p.tree_id FROM place_names n JOIN places p ON p.id = n.place_id WHERE n.id IN (:ids)
            UNION ALL SELECT a.id, p.tree_id FROM place_affiliations a JOIN places p ON p.id = a.place_id WHERE a.id IN (:ids)
            UNION ALL SELECT h.id, p.tree_id FROM place_histories h JOIN places p ON p.id = h.place_id WHERE h.id IN (:ids)
            UNION ALL SELECT n.id, p.tree_id FROM person_names n JOIN persons p ON p.id = n.person_id WHERE n.id IN (:ids)
            UNION ALL SELECT l.id, m.tree_id FROM media_links l JOIN media m ON m.id = l.media_id WHERE l.id IN (:ids)
            """;

    private final JdbcClient jdbc;

    public Access(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AccountPrincipal> current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AccountPrincipal p ? Optional.of(p) : Optional.empty();
    }

    /** null, wenn niemand angemeldet ist */
    public UUID currentAccountId() {
        return current().map(AccountPrincipal::id).orElse(null);
    }

    /** Das Konto aus der Ersteinrichtung. */
    public Optional<UUID> firstAccount() {
        return jdbc.sql("SELECT id FROM accounts ORDER BY created_at, id LIMIT 1")
                .query((rs, i) -> rs.getObject("id", UUID.class)).optional();
    }

    /** Das Konto aus der Ersteinrichtung verwaltet den Server: Nur es lädt weitere Family-Historian-Nutzer ein. */
    public boolean isAdmin(UUID account) {
        return account != null && firstAccount().filter(account::equals).isPresent();
    }

    /** Die Stammbäume des Kontos. */
    public Set<UUID> trees(UUID account) {
        return account == null ? Set.of() : Set.copyOf(jdbc.sql("SELECT tree_id FROM tree_owners WHERE account_id = :account")
                .param("account", account).query((rs, i) -> rs.getObject("tree_id", UUID.class)).list());
    }

    /**
     * Ein neuer Stammbaum gehoert dem angemeldeten Konto; kommt er ohne Anmeldung (Beispieldaten), dem ersten Konto.
     * Gibt es noch gar kein Konto, uebernimmt ihn die Ersteinrichtung.
     */
    public void grantOwner(UUID treeId) {
        UUID account = current().map(AccountPrincipal::id).or(this::firstAccount).orElse(null);
        if (account != null) {
            jdbc.sql("INSERT INTO tree_owners (tree_id, account_id) VALUES (:tree, :account) ON CONFLICT DO NOTHING")
                    .param("tree", treeId).param("account", account).update();
        }
    }

    /** Kennung -> Stammbaum. Unbekannte Kennungen fehlen im Ergebnis. */
    Map<UUID, UUID> treesOf(Collection<UUID> ids) {
        Map<UUID, UUID> found = new HashMap<>();
        jdbc.sql(TREE_OF).param("ids", ids).query(rs -> {
            found.put(rs.getObject("id", UUID.class), rs.getObject("tree_id", UUID.class));
        });
        return found;
    }

    static NotFoundException unknown(UUID id) {
        // Fremde und nicht vorhandene Eintraege sehen gleich aus
        return new NotFoundException("Eintrag", id);
    }
}
