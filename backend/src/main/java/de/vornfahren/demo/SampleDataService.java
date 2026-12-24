package de.vornfahren.demo;

import de.vornfahren.event.EventDtos.EventInput;
import de.vornfahren.event.EventService;
import de.vornfahren.event.EventType;
import de.vornfahren.family.FamilyDtos.AddRelativeRequest;
import de.vornfahren.family.PartnershipType;
import de.vornfahren.family.RelationshipService;
import de.vornfahren.person.NameType;
import de.vornfahren.person.PersonDtos.LifeEventInput;
import de.vornfahren.person.PersonDtos.NameInput;
import de.vornfahren.person.PersonDtos.PersonInput;
import de.vornfahren.person.PersonService;
import de.vornfahren.person.Sex;
import de.vornfahren.place.PlaceDtos.AffiliationInput;
import de.vornfahren.place.PlaceDtos.ExternalIdInput;
import de.vornfahren.place.PlaceDtos.HistoryInput;
import de.vornfahren.place.PlaceDtos.PlaceCreate;
import de.vornfahren.place.PlaceDtos.PlaceSourceInput;
import de.vornfahren.place.PlaceEnums.AffiliationKind;
import de.vornfahren.place.PlaceEnums.HistoryEventType;
import de.vornfahren.place.PlaceService;
import de.vornfahren.source.SourceDtos.CitationInput;
import de.vornfahren.source.SourceDtos.SourceInput;
import de.vornfahren.source.SourceService;
import de.vornfahren.tree.TreeDtos.TreeInput;
import de.vornfahren.tree.TreeService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Legt einen vollstaendig FIKTIVEN Beispielstammbaum mit mehreren historischen Orten an (zum Ausprobieren und fuer
 * Tests). Personen und Ereignisse sind erfunden. Die Ortszugehoerigkeiten (Neugraben: Koenigreich Hannover bis 1866,
 * Provinz Hannover/Preussen bis 1937, seit 1. April 1937 Hamburg durch das Gross-Hamburg-Gesetz) sind als
 * Beispieldaten vereinfacht und im Datensatz als "Beispieldaten" gekennzeichnet; vor eigener Verwendung bitte anhand
 * der angegebenen Quellen pruefen.
 */
@Service
public class SampleDataService {

    public record SampleResult(UUID treeId, UUID neugraben, UUID harburg, UUID beispielstadtNord, UUID beispielstadtSued,
                               UUID johann, UUID gisela) {
    }

    private static final String NOTE = "Beispieldaten (vereinfacht) – bitte vor eigener Verwendung anhand der Quellen prüfen.";

    private final TreeService trees;
    private final PlaceService places;
    private final PersonService persons;
    private final RelationshipService relationships;
    private final EventService events;
    private final SourceService sources;

    public SampleDataService(TreeService trees, PlaceService places, PersonService persons, RelationshipService relationships,
                             EventService events, SourceService sources) {
        this.trees = trees;
        this.places = places;
        this.persons = persons;
        this.relationships = relationships;
        this.events = events;
        this.sources = sources;
    }

    @Transactional
    public SampleResult create() {
        UUID t = trees.create(new TreeInput("Beispielfamilie Beispiel (fiktiv)",
                "Vollständig fiktiver Beispielstammbaum mit historischen Orten (Neugraben 1854 = Königreich Hannover). "
                        + "Personen und Ereignisse sind erfunden, Ortsdaten vereinfacht.")).id();

        // ---- Orte
        UUID deutschland = place(t, "Deutschland", "COUNTRY");
        extraName(deutschland, "Germany", "en");
        UUID hamburg = place(t, "Hamburg", "STATE", 53.5511, 9.9937);
        UUID hannover = place(t, "Königreich Hannover", "KINGDOM");
        extraName(hannover, "Kingdom of Hanover", "en");
        UUID provinzHannover = place(t, "Provinz Hannover", "PROVINCE");
        UUID preussen = place(t, "Preußen", "KINGDOM");
        affiliate(preussen, deutschland, "1871", null);
        affiliate(hamburg, deutschland, "1871", null);
        affiliate(provinzHannover, preussen, "1866", "1946");

        UUID neugraben = place(t, "Neugraben", "VILLAGE", 53.4783, 9.8517);
        UUID harburg = place(t, "Harburg", "TOWN", 53.4609, 9.9831);
        for (UUID p : List.of(neugraben, harburg)) {
            affiliate(p, hannover, "1814", "1866");
            affiliate(p, provinzHannover, "1866", "1937-03-31");
            affiliate(p, hamburg, "1937-04-01", null);
        }
        places.addHistory(neugraben, new HistoryInput(HistoryEventType.TRANSFERRED, "1937-04-01",
                "Übergang an Hamburg durch das Gesetz über Groß-Hamburg und andere Gebietsbereinigungen (in Kraft am 1. April 1937). " + NOTE, hamburg));
        places.addSource(neugraben, new PlaceSourceInput(null, null, null,
                "Gesetz über Groß-Hamburg und andere Gebietsbereinigungen vom 26. Januar 1937; Königreich Hannover (1814–1866). " + NOTE,
                null, "Beispieldaten"));
        places.addExternalId(neugraben, new ExternalIdInput("BEISPIEL", "neugraben-sample", null));

        // zwei gleichnamige, fiktive Orte fuer mehrdeutige Eingaben
        UUID nord = place(t, "Beispielstadt", "TOWN");
        UUID nordLand = place(t, "Herzogtum Nordland (fiktiv)", "STATE");
        affiliate(nord, nordLand, "1700", "1880");
        UUID sued = place(t, "Beispielstadt", "TOWN");
        UUID suedLand = place(t, "Fürstentum Südland (fiktiv)", "STATE");
        affiliate(sued, suedLand, "1750", "1920");

        // ---- Quelle
        var source = sources.create(new SourceInput(t, "Kirchenbuch Neugraben, Taufen 1850–1860 (fiktiv)", "Pastor Beispiel",
                "Handschrift", "Kirchenarchiv Beispielstadt", null, "Fiktive Quelle für den Beispielstammbaum."));

        // ---- Personen (fiktiv), Geburts-/Sterbeorte mit bestaetigter Ortsverknuepfung
        UUID johann = persons.create(person(t, "Johann Heinrich", "Beispiel", Sex.MALE, "12.06.1854", neugraben, "Neugraben",
                "03.02.1921", harburg, "Harburg")).summary().id();
        var johannBirth = events.forPerson(johann).stream().filter(e -> e.type() == EventType.BIRT).findFirst().orElseThrow();
        sources.addCitation(new CitationInput(source.id(), null, null, johannBirth.id(), "Nr. 17", (short) 3,
                "Geboren 12. Juni 1854 zu Neugraben", null));
        events.createForPerson(johann, new EventInput(null, EventType.OCCU, null, "1880", null, null, "Schmied", null));

        var marie = relationships.addPartner(johann, new AddRelativeRequest(null, person(null, "Marie", "Muster", Sex.FEMALE,
                "um 1858", neugraben, "Neugraben", "1930", null, null), null, null, PartnershipType.MARRIAGE));
        events.createForFamily(marie.familyId(), new EventInput(null, EventType.MARR, null, "1880", harburg, "Harburg", null, null));

        UUID karl = relationships.addChild(johann, new AddRelativeRequest(null, person(null, "Karl", "Beispiel", Sex.MALE, "1882",
                neugraben, "Neugraben", null, null, null), marie.familyId(), null, null)).personId();
        relationships.addChild(johann, new AddRelativeRequest(null, person(null, "Anna", "Beispiel", Sex.FEMALE, "1885", harburg,
                "Harburg", null, null, null), marie.familyId(), null, null));
        var erna = relationships.addPartner(karl, new AddRelativeRequest(null, person(null, "Erna", "Probe", Sex.FEMALE, "1888",
                nord, "Beispielstadt", null, null, null), null, null, PartnershipType.MARRIAGE));
        UUID hans = relationships.addChild(karl, new AddRelativeRequest(null, person(null, "Hans", "Beispiel", Sex.MALE, "1912",
                neugraben, "Neugraben", "1980", hamburg, "Hamburg"), erna.familyId(), null, null)).personId();
        UUID gisela = relationships.addChild(hans, new AddRelativeRequest(null, person(null, "Gisela", "Beispiel", Sex.FEMALE, "1950",
                neugraben, "Neugraben", null, null, null), null, null, null)).personId();

        return new SampleResult(t, neugraben, harburg, nord, sued, johann, gisela);
    }

    // ------------------------------------------------------------------ Hilfen

    private UUID place(UUID tree, String name, String type) {
        return places.create(new PlaceCreate(tree, name, "de", type, null, null, NOTE)).id();
    }

    /** Ort mit ungefaehrer Lage (fuer die Kartenansichten der Beispieldaten). */
    private UUID place(UUID tree, String name, String type, double lat, double lon) {
        UUID id = place(tree, name, type);
        places.update(id, new de.vornfahren.place.PlaceDtos.PlaceUpdate(type, java.math.BigDecimal.valueOf(lat), java.math.BigDecimal.valueOf(lon), NOTE));
        return id;
    }

    private void extraName(UUID place, String name, String lang) {
        places.addName(place, new de.vornfahren.place.PlaceDtos.NameInput(name, lang, null, null, null, null, null, null));
    }

    private void affiliate(UUID place, UUID parent, String from, String to) {
        places.addAffiliation(place, new AffiliationInput(parent, AffiliationKind.POLITICAL, from, to, null, null, NOTE));
    }

    private static PersonInput person(UUID tree, String given, String surname, Sex sex, String birth, UUID birthPlaceId,
                                      String birthPlaceText, String death, UUID deathPlaceId, String deathPlaceText) {
        return new PersonInput(tree, sex, null,
                List.of(new NameInput(null, NameType.BIRTH, given, surname, null, null, null, null, true)),
                new LifeEventInput(birth, birthPlaceId, birthPlaceText),
                death == null ? null : new LifeEventInput(death, deathPlaceId, deathPlaceText), null);
    }
}
