package de.vornfahren.person;

import de.vornfahren.event.Event;
import de.vornfahren.event.EventRepository;
import de.vornfahren.family.Family;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.media.Media;
import de.vornfahren.media.MediaLink;
import de.vornfahren.media.MediaLinkRepository;
import de.vornfahren.media.MediaMapper;
import de.vornfahren.media.MediaRepository;
import de.vornfahren.person.PersonDtos.PersonFileDto;
import de.vornfahren.source.Citation;
import de.vornfahren.source.CitationRepository;
import de.vornfahren.source.Source;
import de.vornfahren.source.SourceRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alle Bilder und Dokumente, die zu einer Person gehören. In Family Historian hängen die meisten nicht an der Person
 * selbst, sondern an Ereignissen, an der Ehe und vor allem an Quellenangaben.
 */
@Service
@Transactional(readOnly = true)
public class PersonFilesService {

    private final MediaLinkRepository links;
    private final MediaRepository media;
    private final EventRepository events;
    private final FamilyRepository families;
    private final CitationRepository citations;
    private final SourceRepository sources;

    public PersonFilesService(MediaLinkRepository links, MediaRepository media, EventRepository events, FamilyRepository families,
                              CitationRepository citations, SourceRepository sources) {
        this.links = links;
        this.media = media;
        this.events = events;
        this.families = families;
        this.citations = citations;
        this.sources = sources;
    }

    /** Zuerst die an der Person selbst (in der Reihenfolge aus Family Historian), dann Ereignisse, Ehe und Quellen. */
    public List<PersonFileDto> forPerson(UUID personId) {
        Map<UUID, Set<String>> found = new LinkedHashMap<>();
        links.findByPersonIdOrderBySortOrderAsc(personId).forEach(l -> add(found, l, null));

        List<UUID> familyIds = families.findByMember(personId).stream()
                .filter(f -> f.partners().stream().anyMatch(m -> personId.equals(m.getPersonId()))).map(Family::getId).toList();
        Map<UUID, String> eventLabels = new LinkedHashMap<>();
        events.findByPersonIdOrderBySortOrderAsc(personId).forEach(e -> eventLabels.put(e.getId(), label(e)));
        if (!familyIds.isEmpty()) {
            events.findByFamilyIdIn(familyIds).forEach(e -> eventLabels.put(e.getId(), label(e)));
        }
        if (!eventLabels.isEmpty()) {
            sorted(links.findByEventIdIn(eventLabels.keySet())).forEach(l -> add(found, l, eventLabels.get(l.getEventId())));
        }
        if (!familyIds.isEmpty()) {
            sorted(links.findByFamilyIdIn(familyIds)).forEach(l -> add(found, l, "Familie"));
        }

        List<Citation> cited = new ArrayList<>(citations.findByPersonId(personId));
        if (!familyIds.isEmpty()) {
            cited.addAll(citations.findByFamilyIdIn(familyIds));
        }
        if (!eventLabels.isEmpty()) {
            cited.addAll(citations.findByEventIdIn(eventLabels.keySet()));
        }
        if (!cited.isEmpty()) {
            Map<UUID, Citation> byId = cited.stream().collect(Collectors.toMap(Citation::getId, c -> c, (a, b) -> a, LinkedHashMap::new));
            Map<UUID, String> titles = sources.findByIdIn(cited.stream().map(Citation::getSourceId).distinct().toList()).stream()
                    .collect(Collectors.toMap(Source::getId, Source::getTitle));
            sorted(links.findByCitationIdIn(byId.keySet()))
                    .forEach(l -> add(found, l, context(byId.get(l.getCitationId()), eventLabels, titles)));
        }

        if (found.isEmpty()) {
            return List.of();
        }
        Map<UUID, Media> byId = new HashMap<>();
        media.findByIdIn(List.copyOf(found.keySet())).forEach(m -> byId.put(m.getId(), m));
        return found.entrySet().stream().filter(e -> byId.containsKey(e.getKey()))
                .map(e -> new PersonFileDto(MediaMapper.toDto(byId.get(e.getKey()), false), List.copyOf(e.getValue())))
                .toList();
    }

    private static List<MediaLink> sorted(List<MediaLink> list) {
        return list.stream().sorted(Comparator.comparingInt(MediaLink::getSortOrder)).toList();
    }

    private static void add(Map<UUID, Set<String>> found, MediaLink link, String context) {
        Set<String> contexts = found.computeIfAbsent(link.getMediaId(), k -> new LinkedHashSet<>());
        if (context != null) {
            contexts.add(context);
        }
    }

    private static String label(Event e) {
        String name = e.getCustomType() != null ? e.getCustomType() : e.getType().label();
        return e.getDateOriginal() == null ? name : name + " " + e.getDateOriginal();
    }

    /** z. B. „Geburt 1901 · Kirchenbuch, S. 3“ */
    private static String context(Citation c, Map<UUID, String> eventLabels, Map<UUID, String> titles) {
        StringBuilder text = new StringBuilder();
        if (c.getEventId() != null && eventLabels.containsKey(c.getEventId())) {
            text.append(eventLabels.get(c.getEventId())).append(" · ");
        }
        text.append(titles.getOrDefault(c.getSourceId(), "Quelle"));
        if (c.getPage() != null) {
            text.append(", ").append(c.getPage());
        }
        return text.toString();
    }
}
