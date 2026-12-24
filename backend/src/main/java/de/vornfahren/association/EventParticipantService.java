package de.vornfahren.association;

import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.event.EventType;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.person.Sex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Paten, Zeugen und andere Beteiligte an Ereignissen. Eine Beteiligung ist keine Verwandtschaft und wird ueberall getrennt
 * davon ausgewiesen.
 */
@Service
@Transactional
public class EventParticipantService {

    public enum Role { GODPARENT, WITNESS, OTHER }

    public record Participant(UUID personId, String name, Role role, String roleLabel) {
    }

    /** Beteiligung einer Person an einem fremden Ereignis. owners: die Person(en), deren Ereignis es ist. */
    public record Participation(UUID eventId, EventType eventType, String eventLabel, Role role, String roleLabel,
                                List<Participant> owners, String date, String place) {
    }

    public record EventParticipants(UUID eventId, List<Participant> participants) {
    }

    public record Associations(List<Participation> participations, List<EventParticipants> onOwnEvents) {
    }

    /** Dieselbe Uebernahme wie in Migration V10, beschraenkt auf einen Stammbaum; wiederholbar. */
    private static final String SYNC = """
            INSERT INTO event_participants (event_id, person_id, role, role_original, sort_order)
            SELECT e.id, p.id,
                   CASE
                       WHEN lower(coalesce(s.role_text, '')) ~ '(godparent|godfather|godmother|sponsor|pate|patin)' THEN 'GODPARENT'
                       WHEN lower(coalesce(s.role_text, '')) ~ '(witness|zeug)' THEN 'WITNESS'
                       ELSE 'OTHER'
                   END,
                   left(s.role_text, 200), s.sort_order
            FROM (SELECT r.owner_id, r.tree_id, r.sort_order,
                         substring(r.raw_text FROM '^0 _SHAR @([^@]+)@') AS xref,
                         btrim(substring(r.raw_text FROM '[\\r\\n]1 ROLE ([^\\r\\n]+)')) AS role_text
                  FROM gedcom_raw_records r
                  WHERE r.tree_id = :tree AND r.owner_type = 'EVENT' AND r.parent_path = '' AND r.raw_text LIKE '0 \\_SHAR @%') s
            JOIN events e ON e.id = s.owner_id
            JOIN persons p ON p.tree_id = s.tree_id AND p.gedcom_xref = s.xref
                AND p.import_id IS NOT DISTINCT FROM coalesce(
                    (SELECT o.import_id FROM persons o WHERE o.id = e.person_id),
                    (SELECT o.import_id FROM family_members m JOIN persons o ON o.id = m.person_id WHERE m.family_id = e.family_id ORDER BY m.role DESC, m.position LIMIT 1))
            ON CONFLICT (event_id, person_id, role) DO NOTHING
            """;

    private final JdbcClient jdbc;
    private final PersonRepository persons;

    public EventParticipantService(JdbcClient jdbc, PersonRepository persons) {
        this.jdbc = jdbc;
        this.persons = persons;
    }

    /** Nach einem Import: Beteiligungen aus den aufbewahrten GEDCOM-Strukturen uebernehmen. */
    public int syncFromImport(UUID treeId) {
        return jdbc.sql(SYNC).param("tree", treeId).update();
    }

    public static String roleLabel(Role role, Sex sex, String original) {
        return switch (role) {
            case GODPARENT -> sex == Sex.FEMALE ? "Patin" : sex == Sex.MALE ? "Pate" : "Pate bzw. Patin";
            case WITNESS -> sex == Sex.FEMALE ? "Zeugin" : sex == Sex.MALE ? "Zeuge" : "Zeuge bzw. Zeugin";
            case OTHER -> original == null || original.isBlank() ? "beteiligt" : original;
        };
    }

    private record Row(UUID eventId, EventType type, String date, String place, Role role, String roleOriginal, UUID personId,
                       String name, Sex sex, String ownerIds) {
    }

    @Transactional(readOnly = true)
    public Associations associations(UUID personId) {
        if (!persons.existsById(personId)) {
            throw new NotFoundException("Person", personId);
        }
        // an fremden Ereignissen
        List<Row> mine = query("WHERE x.person_id = :person", personId);
        List<Participation> participations = new ArrayList<>();
        for (Row r : mine) {
            participations.add(new Participation(r.eventId(), r.type(), r.type().label(), r.role(),
                    roleLabel(r.role(), r.sex(), r.roleOriginal()), owners(r.ownerIds()), r.date(), r.place()));
        }
        // Beteiligte an eigenen Ereignissen (auch Familienereignissen wie der Heirat)
        List<Row> own = query("WHERE e.person_id = :person OR e.family_id IN (SELECT family_id FROM family_members "
                + "WHERE person_id = :person AND role = 'PARTNER')", personId);
        Map<UUID, List<Participant>> byEvent = new LinkedHashMap<>();
        for (Row r : own) {
            byEvent.computeIfAbsent(r.eventId(), k -> new ArrayList<>())
                    .add(new Participant(r.personId(), r.name(), r.role(), roleLabel(r.role(), r.sex(), r.roleOriginal())));
        }
        return new Associations(participations, byEvent.entrySet().stream().map(e -> new EventParticipants(e.getKey(), e.getValue())).toList());
    }

    private List<Row> query(String where, UUID personId) {
        return jdbc.sql("SELECT e.id AS event_id, e.type, e.date_original, e.place_original, x.role, x.role_original, p.id AS person_id, "
                        + "p.display_name, p.sex, COALESCE(e.person_id::text, (SELECT string_agg(m.person_id::text, ',' ORDER BY m.position) "
                        + "FROM family_members m WHERE m.family_id = e.family_id AND m.role = 'PARTNER')) AS owner_ids "
                        + "FROM event_participants x JOIN events e ON e.id = x.event_id JOIN persons p ON p.id = x.person_id " + where
                        + " ORDER BY e.date_earliest NULLS LAST, e.id, x.sort_order")
                .param("person", personId)
                .query((rs, i) -> new Row(rs.getObject("event_id", UUID.class), EventType.valueOf(rs.getString("type")),
                        rs.getString("date_original"), rs.getString("place_original"), Role.valueOf(rs.getString("role")),
                        rs.getString("role_original"), rs.getObject("person_id", UUID.class), rs.getString("display_name"),
                        Sex.valueOf(rs.getString("sex")), rs.getString("owner_ids")))
                .list();
    }

    private List<Participant> owners(String ids) {
        if (ids == null || ids.isBlank()) {
            return List.of();
        }
        return persons.findAllById(Arrays.stream(ids.split(",")).map(UUID::fromString).toList()).stream()
                .map(p -> new Participant(p.getId(), p.getDisplayName(), null, null)).toList();
    }
}
