package de.vornfahren.source;

import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.common.web.PageDto;
import de.vornfahren.event.EventRepository;
import de.vornfahren.family.FamilyRepository;
import de.vornfahren.person.PersonRepository;
import de.vornfahren.source.SourceDtos.CitationDto;
import de.vornfahren.source.SourceDtos.CitationInput;
import de.vornfahren.source.SourceDtos.SourceDto;
import de.vornfahren.source.SourceDtos.SourceInput;
import de.vornfahren.tree.TreeRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Quellen und Zitate (Belege fuer Personen, Familien, Ereignisse). */
@Service
@Transactional
public class SourceService {

    private final SourceRepository sources;
    private final CitationRepository citations;
    private final TreeRepository trees;
    private final PersonRepository persons;
    private final FamilyRepository families;
    private final EventRepository events;
    private final de.vornfahren.media.MediaLinkRepository mediaLinks;
    private final de.vornfahren.media.MediaRepository mediaRepo;

    public SourceService(SourceRepository sources, CitationRepository citations, TreeRepository trees,
                         PersonRepository persons, FamilyRepository families, EventRepository events,
                         de.vornfahren.media.MediaLinkRepository mediaLinks, de.vornfahren.media.MediaRepository mediaRepo) {
        this.sources = sources;
        this.citations = citations;
        this.trees = trees;
        this.persons = persons;
        this.families = families;
        this.events = events;
        this.mediaLinks = mediaLinks;
        this.mediaRepo = mediaRepo;
    }

    @Transactional(readOnly = true)
    public PageDto<SourceDto> search(UUID treeId, String q, int page, int size) {
        String query = q == null || q.isBlank() ? null : q.strip();
        var result = sources.search(treeId, query, PageRequest.of(page, Math.min(size, 200), Sort.by(Sort.Order.asc("title").ignoreCase())));
        return PageDto.of(result, this::toDto);
    }

    @Transactional(readOnly = true)
    public SourceDto get(UUID id) {
        return toDto(require(id));
    }

    public SourceDto create(SourceInput in) {
        if (in.treeId() == null) {
            throw new BusinessRuleException("Stammbaum fehlt.");
        }
        trees.findById(in.treeId()).orElseThrow(() -> new NotFoundException("Stammbaum", in.treeId()));
        Source s = new Source();
        s.setTreeId(in.treeId());
        apply(s, in);
        return toDto(sources.save(s));
    }

    public SourceDto update(UUID id, SourceInput in) {
        Source s = require(id);
        apply(s, in);
        return toDto(sources.save(s));
    }

    public void delete(UUID id) {
        Source s = require(id);
        long n = citations.countBySourceId(id);
        if (n > 0) {
            throw new BusinessRuleException("Die Quelle wird noch von " + n + " Beleg(en) verwendet und kann nicht gelöscht werden.");
        }
        sources.delete(s);
    }

    // ------------------------------------------------------------------ Zitate

    public CitationDto addCitation(CitationInput in) {
        Source src = require(in.sourceId());
        int targets = (in.personId() != null ? 1 : 0) + (in.familyId() != null ? 1 : 0) + (in.eventId() != null ? 1 : 0);
        if (targets != 1) {
            throw new BusinessRuleException("Ein Beleg gehört zu genau einer Person, Familie oder einem Ereignis.");
        }
        Citation c = new Citation();
        c.setTreeId(src.getTreeId());
        c.setSourceId(src.getId());
        c.setPersonId(in.personId());
        c.setFamilyId(in.familyId());
        c.setEventId(in.eventId());
        if (in.personId() != null) {
            persons.findById(in.personId()).orElseThrow(() -> new NotFoundException("Person", in.personId()));
        }
        if (in.familyId() != null) {
            families.findById(in.familyId()).orElseThrow(() -> new NotFoundException("Familie", in.familyId()));
        }
        if (in.eventId() != null) {
            events.findById(in.eventId()).orElseThrow(() -> new NotFoundException("Ereignis", in.eventId()));
        }
        c.setPage(blank(in.page()));
        c.setQuality(in.quality());
        c.setDataText(blank(in.dataText()));
        c.setNotes(blank(in.notes()));
        return toDto(citations.save(c), src.getTitle(), List.of());
    }

    public void deleteCitation(UUID id) {
        citations.deleteById(id);
    }

    @Transactional(readOnly = true)
    public List<CitationDto> forPerson(UUID personId) {
        List<UUID> eventIds = events.findByPersonIdOrderBySortOrderAsc(personId).stream().map(e -> e.getId()).toList();
        List<Citation> all = new java.util.ArrayList<>(citations.findByPersonId(personId));
        if (!eventIds.isEmpty()) {
            all.addAll(citations.findByEventIdIn(eventIds));
        }
        return toDtos(all);
    }

    @Transactional(readOnly = true)
    public List<CitationDto> forSource(UUID sourceId) {
        return toDtos(citations.findBySourceId(sourceId));
    }

    private List<CitationDto> toDtos(List<Citation> list) {
        var titles = sources.findByIdIn(list.stream().map(Citation::getSourceId).distinct().toList()).stream()
                .collect(java.util.stream.Collectors.toMap(Source::getId, Source::getTitle));
        var links = list.isEmpty() ? List.<de.vornfahren.media.MediaLink>of()
                : mediaLinks.findByCitationIdIn(list.stream().map(Citation::getId).toList());
        var mediaById = mediaRepo.findByIdIn(links.stream().map(de.vornfahren.media.MediaLink::getMediaId).distinct().toList()).stream()
                .collect(java.util.stream.Collectors.toMap(de.vornfahren.media.Media::getId, m -> m));
        var byCitation = new java.util.HashMap<UUID, List<de.vornfahren.media.MediaDtos.MediaDto>>();
        links.stream().sorted(java.util.Comparator.comparingInt(de.vornfahren.media.MediaLink::getSortOrder)).forEach(l -> {
            var m = mediaById.get(l.getMediaId());
            if (m != null) {
                byCitation.computeIfAbsent(l.getCitationId(), k -> new java.util.ArrayList<>()).add(de.vornfahren.media.MediaMapper.toDto(m, false));
            }
        });
        return list.stream().map(c -> toDto(c, titles.get(c.getSourceId()), byCitation.getOrDefault(c.getId(), List.of()))).toList();
    }

    private Source require(UUID id) {
        return sources.findById(id).orElseThrow(() -> new NotFoundException("Quelle", id));
    }

    private void apply(Source s, SourceInput in) {
        s.setTitle(in.title().strip());
        s.setAuthor(blank(in.author()));
        s.setPublication(blank(in.publication()));
        s.setRepository(blank(in.repository()));
        s.setUrl(blank(in.url()));
        s.setNotes(blank(in.notes()));
    }

    private SourceDto toDto(Source s) {
        return new SourceDto(s.getId(), s.getTreeId(), s.getTitle(), s.getAuthor(), s.getPublication(), s.getRepository(),
                s.getUrl(), s.getNotes(), citations.countBySourceId(s.getId()));
    }

    private CitationDto toDto(Citation c, String title, List<de.vornfahren.media.MediaDtos.MediaDto> media) {
        return new CitationDto(c.getId(), c.getSourceId(), title, c.getPersonId(), c.getFamilyId(), c.getEventId(),
                c.getPage(), c.getQuality(), c.getDataText(), c.getNotes(), media);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
