package de.vornfahren.place;

import de.vornfahren.common.date.FuzzyPeriod;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.place.PlaceDtos.*;
import de.vornfahren.place.PlaceEnums.AffiliationKind;
import de.vornfahren.place.PlaceEnums.Confidence;
import de.vornfahren.place.PlaceEnums.Origin;
import de.vornfahren.place.PlaceEnums.PlaceNameType;
import de.vornfahren.place.PlaceEnums.Validity;
import de.vornfahren.tree.TreeRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Verwaltung der historischen Orte: Ort, Namen, Zugehoerigkeiten, Ortsgeschichte, Kennungen, Belege. */
@Service
@Transactional
public class PlaceService {

    private final PlaceRepository places;
    private final PlaceNameRepository names;
    private final PlaceAffiliationRepository affiliations;
    private final PlaceHistoryRepository histories;
    private final PlaceExternalIdentifierRepository externalIds;
    private final PlaceSourceRepository sources;
    private final PlaceTypeRepository types;
    private final TreeRepository trees;
    private final PlaceContextService contexts;

    public PlaceService(PlaceRepository places, PlaceNameRepository names, PlaceAffiliationRepository affiliations,
                        PlaceHistoryRepository histories, PlaceExternalIdentifierRepository externalIds,
                        PlaceSourceRepository sources, PlaceTypeRepository types, TreeRepository trees,
                        PlaceContextService contexts) {
        this.places = places;
        this.names = names;
        this.affiliations = affiliations;
        this.histories = histories;
        this.externalIds = externalIds;
        this.sources = sources;
        this.types = types;
        this.trees = trees;
        this.contexts = contexts;
    }

    // ------------------------------------------------------------------ Ort

    public PlaceDto create(PlaceCreate in) {
        trees.findById(in.treeId()).orElseThrow(() -> new NotFoundException("Stammbaum", in.treeId()));
        Place p = new Place();
        p.setTreeId(in.treeId());
        applyBasics(p, in.typeCode(), in.latitude(), in.longitude(), in.notes());
        p = places.save(p);
        PlaceName n = new PlaceName();
        n.setPlaceId(p.getId());
        n.setName(in.name().strip());
        n.setLanguage(blankToNull(in.language()));
        n.setValidity(Validity.UNDATED);
        names.save(n);
        return get(p.getId());
    }

    public PlaceDto update(UUID id, PlaceUpdate in) {
        Place p = require(id);
        applyBasics(p, in.typeCode(), in.latitude(), in.longitude(), in.notes());
        places.save(p);
        return get(id);
    }

    public void delete(UUID id) {
        require(id);
        places.deleteById(id);
    }

    @Transactional(readOnly = true)
    public PlaceDto get(UUID id) {
        Place p = require(id);
        Map<String, String> typeLabels = typeLabels();
        List<PlaceAffiliation> affs = affiliations.findByPlaceId(id);
        Map<UUID, String> parentNames = displayNames(affs.stream().map(PlaceAffiliation::getParentPlaceId).collect(Collectors.toSet()));
        List<PlaceHistory> hist = histories.findByPlaceIdOrderByDateEarliestAsc(id);
        Set<UUID> relatedIds = hist.stream().map(PlaceHistory::getRelatedPlaceId).filter(x -> x != null).collect(Collectors.toSet());
        Map<UUID, String> relatedNames = displayNames(relatedIds);

        return new PlaceDto(p.getId(), p.getTreeId(), p.getTypeCode(), typeLabels.get(p.getTypeCode()),
                p.getLatitude(), p.getLongitude(), p.getNotes(), p.getOrigin(),
                contexts.context(id, null, null).modernLabel(),
                names.findByPlaceId(id).stream().sorted(nameOrder()).map(PlaceService::toDto).toList(),
                affs.stream().sorted(Comparator.comparing(a -> a.getPeriod().getStartEarliest(), Comparator.nullsFirst(Comparator.naturalOrder())))
                        .map(a -> new AffiliationDto(a.getId(), a.getParentPlaceId(), parentNames.get(a.getParentPlaceId()),
                                a.getKind(), a.getKind().label(), a.getValidity(), period(a.getPeriod()), a.getOrigin(),
                                a.getConfidence(), a.getNote())).toList(),
                hist.stream().map(h -> new HistoryDto(h.getId(), h.getEventType(), h.getEventType().label(), h.getDateText(),
                        h.getDescription(), h.getRelatedPlaceId(), relatedNames.get(h.getRelatedPlaceId()), h.getOrigin())).toList(),
                externalIds.findByPlaceId(id).stream().map(e -> new ExternalIdDto(e.getId(), e.getSystem(), e.getIdentifier(), e.getUri())).toList(),
                sources.findByPlaceId(id).stream().map(s -> new PlaceSourceDto(s.getId(), s.getTargetType(), s.getTargetId(),
                        s.getSourceId(), s.getReference(), s.getUrl(), s.getAttribution())).toList());
    }

    @Transactional(readOnly = true)
    public List<PlaceListItem> list(UUID treeId, String q, int limit) {
        List<UUID> ids;
        if (q == null || q.isBlank()) {
            ids = places.findByTreeIdOrderByCreatedAtDesc(treeId, PageRequest.of(0, limit)).stream().map(Place::getId).toList();
        } else {
            ids = places.searchIdsByName(treeId, q.strip()).stream().limit(limit).toList();
        }
        Map<String, String> typeLabels = typeLabels();
        Map<UUID, Place> byId = places.findAllById(ids).stream().collect(Collectors.toMap(Place::getId, Function.identity()));
        List<PlaceListItem> out = new ArrayList<>();
        for (UUID id : ids) {
            Place p = byId.get(id);
            if (p == null) {
                continue;
            }
            var ctx = contexts.context(id, null, null);
            out.add(new PlaceListItem(id, p.getTypeCode(), typeLabels.get(p.getTypeCode()), ctx.modernLabel(), p.getOrigin(),
                    names.findByPlaceId(id).size(), ctx.hasHistoricalData()));
        }
        out.sort(Comparator.comparing(PlaceListItem::modernLabel, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    @Transactional(readOnly = true)
    public List<PlaceTypeDto> placeTypes() {
        return types.findAllByOrderByRankAsc().stream().map(t -> new PlaceTypeDto(t.getCode(), t.getLabelDe(), t.getRank())).toList();
    }

    // ------------------------------------------------------------------ Namen

    public PlaceDto addName(UUID placeId, NameInput in) {
        require(placeId);
        PlaceName n = new PlaceName();
        n.setPlaceId(placeId);
        applyName(n, in);
        names.save(n);
        return get(placeId);
    }

    public PlaceDto updateName(UUID placeId, UUID nameId, NameInput in) {
        PlaceName n = names.findById(nameId).filter(x -> x.getPlaceId().equals(placeId))
                .orElseThrow(() -> new NotFoundException("Ortsname", nameId));
        applyName(n, in);
        names.save(n);
        return get(placeId);
    }

    public PlaceDto deleteName(UUID placeId, UUID nameId) {
        PlaceName n = names.findById(nameId).filter(x -> x.getPlaceId().equals(placeId))
                .orElseThrow(() -> new NotFoundException("Ortsname", nameId));
        if (names.findByPlaceId(placeId).size() <= 1) {
            throw new BusinessRuleException("Ein Ort braucht mindestens einen Namen.");
        }
        names.delete(n);
        return get(placeId);
    }

    private void applyName(PlaceName n, NameInput in) {
        n.setName(in.name().strip());
        n.setLanguage(blankToNull(in.language()));
        n.setNameType(in.type() == null ? PlaceNameType.OFFICIAL : in.type());
        n.setPeriod(FuzzyPeriod.of(blankToNull(in.from()), blankToNull(in.to())));
        n.setValidity(resolveValidity(in.validity(), in.from(), in.to()));
        n.setConfidence(in.confidence() == null ? Confidence.CERTAIN : in.confidence());
        n.setNote(blankToNull(in.note()));
    }

    // ------------------------------------------------------------------ Zugehoerigkeiten

    public PlaceDto addAffiliation(UUID placeId, AffiliationInput in) {
        require(placeId);
        PlaceAffiliation a = new PlaceAffiliation();
        a.setPlaceId(placeId);
        applyAffiliation(a, in);
        affiliations.save(a);
        return get(placeId);
    }

    public PlaceDto updateAffiliation(UUID placeId, UUID affId, AffiliationInput in) {
        PlaceAffiliation a = affiliations.findById(affId).filter(x -> x.getPlaceId().equals(placeId))
                .orElseThrow(() -> new NotFoundException("Zugehörigkeit", affId));
        applyAffiliation(a, in);
        affiliations.save(a);
        return get(placeId);
    }

    public PlaceDto deleteAffiliation(UUID placeId, UUID affId) {
        PlaceAffiliation a = affiliations.findById(affId).filter(x -> x.getPlaceId().equals(placeId))
                .orElseThrow(() -> new NotFoundException("Zugehörigkeit", affId));
        affiliations.delete(a);
        return get(placeId);
    }

    private void applyAffiliation(PlaceAffiliation a, AffiliationInput in) {
        Place self = require(a.getPlaceId());
        Place parent = require(in.parentPlaceId());
        if (!parent.getTreeId().equals(self.getTreeId())) {
            throw new BusinessRuleException("Der übergeordnete Ort gehört zu einem anderen Stammbaum.");
        }
        if (parent.getId().equals(self.getId())) {
            throw new BusinessRuleException("Ein Ort kann nicht zu sich selbst gehören.");
        }
        a.setParentPlaceId(parent.getId());
        a.setKind(in.kind() == null ? AffiliationKind.ADMINISTRATIVE : in.kind());
        a.setPeriod(FuzzyPeriod.of(blankToNull(in.from()), blankToNull(in.to())));
        a.setValidity(resolveValidity(in.validity(), in.from(), in.to()));
        a.setConfidence(in.confidence() == null ? Confidence.CERTAIN : in.confidence());
        a.setNote(blankToNull(in.note()));
    }

    // ------------------------------------------------------------------ Ortsgeschichte, Kennungen, Belege

    public PlaceDto addHistory(UUID placeId, HistoryInput in) {
        require(placeId);
        PlaceHistory h = new PlaceHistory();
        h.setPlaceId(placeId);
        applyHistory(h, in);
        histories.save(h);
        return get(placeId);
    }

    public PlaceDto updateHistory(UUID placeId, UUID id, HistoryInput in) {
        PlaceHistory h = histories.findById(id).filter(x -> x.getPlaceId().equals(placeId))
                .orElseThrow(() -> new NotFoundException("Ortsgeschichte", id));
        applyHistory(h, in);
        histories.save(h);
        return get(placeId);
    }

    public PlaceDto deleteHistory(UUID placeId, UUID id) {
        PlaceHistory h = histories.findById(id).filter(x -> x.getPlaceId().equals(placeId))
                .orElseThrow(() -> new NotFoundException("Ortsgeschichte", id));
        histories.delete(h);
        return get(placeId);
    }

    private void applyHistory(PlaceHistory h, HistoryInput in) {
        h.setEventType(in.eventType());
        h.applyDate(blankToNull(in.date()));
        h.setDescription(blankToNull(in.description()));
        h.setRelatedPlaceId(in.relatedPlaceId());
    }

    public PlaceDto addExternalId(UUID placeId, ExternalIdInput in) {
        require(placeId);
        boolean exists = externalIds.findByPlaceId(placeId).stream()
                .anyMatch(e -> e.getSystem().equalsIgnoreCase(in.system()) && e.getIdentifier().equals(in.identifier()));
        if (!exists) {
            PlaceExternalIdentifier e = new PlaceExternalIdentifier();
            e.setPlaceId(placeId);
            e.setSystem(in.system().strip().toUpperCase());
            e.setIdentifier(in.identifier().strip());
            e.setUri(blankToNull(in.uri()));
            externalIds.save(e);
        }
        return get(placeId);
    }

    public PlaceDto deleteExternalId(UUID placeId, UUID id) {
        externalIds.findById(id).filter(x -> x.getPlaceId().equals(placeId)).ifPresent(externalIds::delete);
        return get(placeId);
    }

    public PlaceDto addSource(UUID placeId, PlaceSourceInput in) {
        require(placeId);
        if (in.sourceId() == null && blankToNull(in.reference()) == null && blankToNull(in.url()) == null) {
            throw new BusinessRuleException("Bitte eine Quelle, einen Verweis oder eine URL angeben.");
        }
        PlaceSource s = new PlaceSource();
        s.setPlaceId(placeId);
        s.setTargetType(in.targetType() == null ? PlaceEnums.SourceTarget.PLACE : in.targetType());
        s.setTargetId(in.targetId());
        s.setSourceId(in.sourceId());
        s.setReference(blankToNull(in.reference()));
        s.setUrl(blankToNull(in.url()));
        s.setAttribution(blankToNull(in.attribution()));
        sources.save(s);
        return get(placeId);
    }

    public PlaceDto deleteSource(UUID placeId, UUID id) {
        sources.findById(id).filter(x -> x.getPlaceId().equals(placeId)).ifPresent(sources::delete);
        return get(placeId);
    }

    // ------------------------------------------------------------------ Hilfen

    Place require(UUID id) {
        return places.findById(id).orElseThrow(() -> new NotFoundException("Ort", id));
    }

    private void applyBasics(Place p, String typeCode, java.math.BigDecimal lat, java.math.BigDecimal lon, String notes) {
        String code = blankToNull(typeCode);
        if (code != null && !types.existsById(code)) {
            throw new BusinessRuleException("Unbekannter Ortstyp: " + code);
        }
        p.setTypeCode(code);
        p.setLatitude(lat);
        p.setLongitude(lon);
        p.setNotes(blankToNull(notes));
    }

    private static Validity resolveValidity(Validity explicit, String from, String to) {
        if (explicit != null) {
            return explicit;
        }
        return blankToNull(from) != null || blankToNull(to) != null ? Validity.DATED : Validity.UNDATED;
    }

    private static PeriodDto period(FuzzyPeriod p) {
        return new PeriodDto(p.getStartText(), p.getEndText());
    }

    private static NameDto toDto(PlaceName n) {
        return new NameDto(n.getId(), n.getName(), n.getLanguage(), n.getNameType(), n.getValidity(), period(n.getPeriod()),
                n.getOrigin(), n.getConfidence(), n.getNote());
    }

    private static Comparator<PlaceName> nameOrder() {
        return Comparator.comparing((PlaceName n) -> n.getPeriod().getStartEarliest(), Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(PlaceName::getName);
    }

    private Map<String, String> typeLabels() {
        return types.findAll().stream().collect(Collectors.toMap(PlaceType::getCode, PlaceType::getLabelDe));
    }

    /** Anzeigename (heutiger/bester Name) fuer eine Menge von Orten. */
    private Map<UUID, String> displayNames(Set<UUID> ids) {
        Map<UUID, String> out = new java.util.HashMap<>();
        for (UUID id : new HashSet<>(ids)) {
            places.findById(id).ifPresent(p -> out.put(id, contexts.context(id, null, null).modernName()));
        }
        return out;
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
