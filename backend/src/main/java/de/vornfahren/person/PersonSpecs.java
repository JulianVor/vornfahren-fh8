package de.vornfahren.person;

import de.vornfahren.person.PersonDtos.PersonSearchCriteria;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

/** Dynamische Suche: Namen (alle Namensvarianten), Geburts-/Sterbejahr, Orte, Geschlecht. */
final class PersonSpecs {
    private PersonSpecs() {
    }

    static Specification<Person> from(PersonSearchCriteria c) {
        return (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("treeId"), c.treeId()));

            if (notBlank(c.q())) {
                for (String token : c.q().strip().split("\\s+")) {
                    ps.add(nameExists(root, cb, query.subquery(Integer.class), token, null, null));
                }
            }
            if (notBlank(c.given())) {
                ps.add(nameExists(root, cb, query.subquery(Integer.class), null, c.given().strip(), null));
            }
            if (notBlank(c.surname())) {
                ps.add(nameExists(root, cb, query.subquery(Integer.class), null, null, c.surname().strip()));
            }
            if (c.birthYearFrom() != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("birthYearTo"), c.birthYearFrom()));
            }
            if (c.birthYearTo() != null) {
                ps.add(cb.lessThanOrEqualTo(root.get("birthYearFrom"), c.birthYearTo()));
            }
            if (c.deathYearFrom() != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("deathYearTo"), c.deathYearFrom()));
            }
            if (c.deathYearTo() != null) {
                ps.add(cb.lessThanOrEqualTo(root.get("deathYearFrom"), c.deathYearTo()));
            }
            if (notBlank(c.birthPlace())) {
                ps.add(cb.like(cb.lower(root.get("birthPlace")), contains(c.birthPlace())));
            }
            if (notBlank(c.deathPlace())) {
                ps.add(cb.like(cb.lower(root.get("deathPlace")), contains(c.deathPlace())));
            }
            if (c.sex() != null) {
                ps.add(cb.equal(root.get("sex"), c.sex()));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
    }

    /** EXISTS(select 1 from person_names n where n.person = p and ...) - beruecksichtigt alle Namensvarianten. */
    private static Predicate nameExists(Root<Person> root, CriteriaBuilder cb, Subquery<Integer> sub, String anyToken,
                                        String given, String surname) {
        var n = sub.from(PersonName.class);
        List<Predicate> conds = new ArrayList<>();
        conds.add(cb.equal(n.get("person"), root));
        if (anyToken != null) {
            String pat = contains(anyToken);
            conds.add(cb.or(
                    cb.like(cb.lower(cb.coalesce(n.get("given"), "")), pat),
                    cb.like(cb.lower(cb.coalesce(n.get("surname"), "")), pat),
                    cb.like(cb.lower(cb.coalesce(n.get("nickname"), "")), pat)));
        }
        if (given != null) {
            conds.add(cb.like(cb.lower(cb.coalesce(n.get("given"), "")), contains(given)));
        }
        if (surname != null) {
            conds.add(cb.like(cb.lower(cb.coalesce(n.get("surname"), "")), contains(surname)));
        }
        sub.select(cb.literal(1)).where(conds.toArray(Predicate[]::new));
        return cb.exists(sub);
    }

    private static String contains(String s) {
        String esc = s.strip().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + esc + "%";
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
