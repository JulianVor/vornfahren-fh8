package de.vornfahren.gov;

import de.vornfahren.common.date.FuzzyPeriod;
import de.vornfahren.common.date.InvalidDateException;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.gov.GovGateway.GovName;
import de.vornfahren.gov.GovGateway.GovObject;
import de.vornfahren.gov.GovGateway.GovRelation;
import de.vornfahren.place.Place;
import de.vornfahren.place.PlaceAffiliation;
import de.vornfahren.place.PlaceAffiliationRepository;
import de.vornfahren.place.PlaceEnums;
import de.vornfahren.place.PlaceExternalIdentifier;
import de.vornfahren.place.PlaceExternalIdentifierRepository;
import de.vornfahren.place.PlaceName;
import de.vornfahren.place.PlaceNameRepository;
import de.vornfahren.place.PlaceRepository;
import de.vornfahren.place.PlaceSource;
import de.vornfahren.place.PlaceSourceRepository;
import de.vornfahren.place.PlaceTypeRepository;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Uebernimmt GOV-Objekte mit allen Informationen (historische Namen, Verwaltungszugehoerigkeiten mit Zeitraeumen,
 * Ortstyp, Koordinaten, GOV-ID, Quelle/Attribution) - entweder als neuer Ort oder als Anreicherung eines vorhandenen
 * Ortes (z. B. aus einem GEDCOM-Text). Uebergeordnete Objekte werden als lokale Orte angelegt bzw. wiederverwendet.
 * Anreichern ergaenzt nur, was fehlt: bestehende Angaben (auch ungepruefte aus GEDCOM) werden nie ueberschrieben oder geloescht.
 */
@Service
@Transactional
public class GovImportService {

    private static final int MAX_DEPTH = 8;
    /** Hoechstzahl neu angelegter Orte je Uebernahme (Schutz vor sehr grossen Hierarchien). */
    private static final int MAX_NEW_PLACES = 250;
    static final String ITEM_URL = "https://gov.genealogy.net/item/show/";

    /** Ergebnis einer Anreicherung. */
    public record EnrichResult(UUID placeId, int namesAdded, int affiliationsAdded, int placesCreated, boolean typeSet, boolean positionSet) {
    }

    private static final class Ctx {
        final Map<String, UUID> done = new HashMap<>();
        int created;
    }

    private final GovService gov;
    private final PlaceRepository places;
    private final PlaceNameRepository names;
    private final PlaceAffiliationRepository affiliations;
    private final PlaceExternalIdentifierRepository externalIds;
    private final PlaceSourceRepository sources;
    private final PlaceTypeRepository types;

    public GovImportService(GovService gov, PlaceRepository places, PlaceNameRepository names,
                            PlaceAffiliationRepository affiliations, PlaceExternalIdentifierRepository externalIds,
                            PlaceSourceRepository sources, PlaceTypeRepository types) {
        this.gov = gov;
        this.places = places;
        this.names = names;
        this.affiliations = affiliations;
        this.externalIds = externalIds;
        this.sources = sources;
        this.types = types;
    }

    /** @return ID des lokalen Ortes (bereits vorhanden oder neu angelegt). */
    public UUID importPlace(UUID treeId, String govId) {
        return ensure(treeId, govId, new Ctx(), 0);
    }

    /** Reichert einen vorhandenen lokalen Ort mit den GOV-Daten des Objekts an. */
    public EnrichResult enrichPlace(UUID placeId, String govId) {
        Place place = places.findById(placeId).orElseThrow(() -> new NotFoundException("Ort", placeId));
        for (PlaceExternalIdentifier e : externalIds.findByPlaceId(placeId)) {
            if (PlaceExternalIdentifier.SYSTEM_GOV.equals(e.getSystem()) && !e.getIdentifier().equals(govId)) {
                throw new BusinessRuleException("Der Ort ist bereits mit dem GOV-Objekt " + e.getIdentifier() + " verknüpft.");
            }
        }
        GovObject obj = gov.getObject(govId).orElseThrow(() -> new NotFoundException("GOV-Objekt", govId));
        Ctx ctx = new Ctx();
        ctx.done.put(govId, placeId);
        EnrichResult result = populate(place, obj, ctx, 0);
        if (place.getLatitude() == null && obj.latitude() == null && ownsPosition(place)) {
            var computed = gov.position(govId);
            if (computed.isPresent()) {
                place.setLatitude(BigDecimal.valueOf(computed.get()[0]).setScale(6, java.math.RoundingMode.HALF_UP));
                place.setLongitude(BigDecimal.valueOf(computed.get()[1]).setScale(6, java.math.RoundingMode.HALF_UP));
                places.save(place);
                return new EnrichResult(result.placeId(), result.namesAdded(), result.affiliationsAdded(), result.placesCreated(),
                        result.typeSet(), true);
            }
        }
        return result;
    }

    /**
     * Ordnet gespeicherte GOV-Zugehoerigkeiten neu ein, die frueher als Verwaltungszugehoerigkeit uebernommen wurden,
     * obwohl der uebergeordnete Ort ein Gericht oder ein kirchliches Objekt ist.
     *
     * @return Zahl der korrigierten Zugehoerigkeiten
     */
    public int reclassifyAffiliations(UUID treeId) {
        int changed = 0;
        for (UUID parentId : places.findByTreeIdAndOrigin(treeId, PlaceEnums.Origin.GOV).stream().map(Place::getId).toList()) {
            var wrong = affiliations.findByParentPlaceId(parentId).stream()
                    .filter(a -> a.getOrigin() == PlaceEnums.Origin.GOV && a.getKind() == PlaceEnums.AffiliationKind.ADMINISTRATIVE).toList();
            if (wrong.isEmpty()) {
                continue;
            }
            String govId = externalIds.findByPlaceId(parentId).stream()
                    .filter(e -> PlaceExternalIdentifier.SYSTEM_GOV.equals(e.getSystem())).map(PlaceExternalIdentifier::getIdentifier)
                    .findFirst().orElse(null);
            if (govId == null) {
                continue;
            }
            var kind = gov.kindOf(new GovGateway.GovRelation(govId, PlaceEnums.AffiliationKind.ADMINISTRATIVE, null, null));
            if (kind != PlaceEnums.AffiliationKind.ADMINISTRATIVE) {
                for (var a : wrong) {
                    a.setKind(kind);
                    affiliations.save(a);
                    changed++;
                }
            }
        }
        return changed;
    }

    private UUID ensure(UUID treeId, String govId, Ctx ctx, int depth) {
        UUID known = ctx.done.get(govId);
        if (known != null) {
            return known;
        }
        var existing = places.findByExternalIdentifier(treeId, PlaceExternalIdentifier.SYSTEM_GOV, govId);
        if (!existing.isEmpty()) {
            ctx.done.put(govId, existing.get(0));
            return existing.get(0);
        }
        GovObject obj = gov.getObject(govId).orElseThrow(() -> new NotFoundException("GOV-Objekt", govId));
        Place p = new Place();
        p.setTreeId(treeId);
        p.setOrigin(PlaceEnums.Origin.GOV);
        p = places.save(p);
        ctx.done.put(govId, p.getId());
        ctx.created++;
        populate(p, obj, ctx, depth);
        return p.getId();
    }

    private EnrichResult populate(Place p, GovObject obj, Ctx ctx, int depth) {
        UUID treeId = p.getTreeId();
        boolean typeSet = false;
        boolean positionSet = false;
        if (p.getTypeCode() == null) {
            var code = obj.types().stream().map(GovGateway.GovType::typeCode).filter(types::existsById).findFirst();
            if (code.isPresent()) {
                p.setTypeCode(code.get());
                typeSet = true;
            }
        }
        if (p.getLatitude() == null && obj.latitude() != null && obj.longitude() != null && ownsPosition(p)) {
            p.setLatitude(BigDecimal.valueOf(obj.latitude()));
            p.setLongitude(BigDecimal.valueOf(obj.longitude()));
            positionSet = true;
        }
        places.save(p);

        // Namen: nur ergaenzen, was noch fehlt
        var existingNames = names.findByPlaceId(p.getId());
        int namesAdded = 0;
        for (GovName n : obj.names()) {
            boolean present = existingNames.stream().anyMatch(e -> e.getName().equalsIgnoreCase(n.name())
                    && (e.getLanguage() == null || Objects.equals(lang(e.getLanguage()), lang(n.language())))
                    && Objects.equals(e.getPeriod().getStartText(), n.begin()) && Objects.equals(e.getPeriod().getEndText(), n.end()));
            if (!present) {
                PlaceName pn = new PlaceName();
                pn.setPlaceId(p.getId());
                pn.setName(n.name());
                pn.setLanguage(n.language());
                pn.setOrigin(PlaceEnums.Origin.GOV);
                applyPeriod(pn.getPeriod(), n.begin(), n.end(), pn::setValidity, pn::setNote);
                names.save(pn);
                namesAdded++;
            }
        }
        if (existingNames.isEmpty() && obj.names().isEmpty()) {
            PlaceName pn = new PlaceName();
            pn.setPlaceId(p.getId());
            pn.setName(obj.primaryName());
            pn.setValidity(PlaceEnums.Validity.UNDATED);
            pn.setOrigin(PlaceEnums.Origin.GOV);
            names.save(pn);
            namesAdded++;
        }

        boolean hasId = externalIds.findByPlaceId(p.getId()).stream()
                .anyMatch(e -> PlaceExternalIdentifier.SYSTEM_GOV.equals(e.getSystem()) && e.getIdentifier().equals(obj.govId()));
        if (!hasId) {
            PlaceExternalIdentifier ext = new PlaceExternalIdentifier();
            ext.setPlaceId(p.getId());
            ext.setSystem(PlaceExternalIdentifier.SYSTEM_GOV);
            ext.setIdentifier(obj.govId());
            ext.setUri(ITEM_URL + obj.govId());
            externalIds.save(ext);
        }
        boolean hasSource = sources.findByPlaceId(p.getId()).stream().anyMatch(s -> (ITEM_URL + obj.govId()).equals(s.getUrl()));
        if (!hasSource) {
            PlaceSource src = new PlaceSource();
            src.setPlaceId(p.getId());
            src.setReference("GOV – Geschichtliches Ortsverzeichnis, Objekt " + obj.govId());
            src.setUrl(ITEM_URL + obj.govId());
            src.setAttribution(gov.attribution());
            sources.save(src);
        }

        // Zugehoerigkeiten (Verwaltungshierarchie mit Zeitraeumen)
        int affAdded = 0;
        int createdBefore = ctx.created;
        if (depth < MAX_DEPTH) {
            var existingAff = affiliations.findByPlaceId(p.getId());
            for (GovRelation r : obj.relations()) {
                if (ctx.created >= MAX_NEW_PLACES && places.findByExternalIdentifier(treeId, PlaceExternalIdentifier.SYSTEM_GOV, r.parentGovId()).isEmpty()
                        && !ctx.done.containsKey(r.parentGovId())) {
                    continue;   // Budget fuer neue Orte erschoepft
                }
                UUID parent;
                try {
                    parent = ensure(treeId, r.parentGovId(), ctx, depth + 1);
                } catch (NotFoundException e) {
                    continue; // uebergeordnetes Objekt fehlt in GOV - nichts erfinden
                }
                if (parent.equals(p.getId())) {
                    continue;
                }
                final var kind = gov.kindOf(r);
                boolean present = existingAff.stream().anyMatch(a -> a.getParentPlaceId().equals(parent) && a.getKind() == kind
                        && a.getOrigin() == PlaceEnums.Origin.GOV
                        && Objects.equals(a.getPeriod().getStartText(), r.begin()) && Objects.equals(a.getPeriod().getEndText(), r.end()));
                if (!present) {
                    PlaceAffiliation a = new PlaceAffiliation();
                    a.setPlaceId(p.getId());
                    a.setParentPlaceId(parent);
                    a.setKind(gov.kindOf(r));
                    a.setOrigin(PlaceEnums.Origin.GOV);
                    applyPeriod(a.getPeriod(), r.begin(), r.end(), a::setValidity, a::setNote);
                    affiliations.save(a);
                    affAdded++;
                }
            }
        }
        return new EnrichResult(p.getId(), namesAdded, affAdded, ctx.created - createdBefore, typeSet, positionSet);
    }

    /** Orte aus Family Historian bekommen ihre Koordinaten allein von dort. */
    private static boolean ownsPosition(Place p) {
        return p.getOrigin() != PlaceEnums.Origin.GEDCOM_IMPORT;
    }

    private static String lang(String l) {
        return l == null ? null : l.toLowerCase(Locale.ROOT);
    }

    private interface Setter<T> {
        void accept(T t);
    }

    /** Zeitraum uebernehmen; unverstaendliche Angaben bleiben als Notiz erhalten und gelten als undatiert. */
    private static void applyPeriod(FuzzyPeriod period, String begin, String end, Setter<PlaceEnums.Validity> validity,
                                    Setter<String> note) {
        try {
            period.applyStart(blank(begin));
            period.applyEnd(blank(end));
            validity.accept(blank(begin) != null || blank(end) != null ? PlaceEnums.Validity.DATED : PlaceEnums.Validity.UNDATED);
        } catch (InvalidDateException e) {
            validity.accept(PlaceEnums.Validity.UNDATED);
            note.accept("GOV-Zeitangabe nicht auswertbar: " + begin + " – " + end);
        }
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
