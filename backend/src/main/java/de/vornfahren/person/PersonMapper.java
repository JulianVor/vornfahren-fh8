package de.vornfahren.person;

import de.vornfahren.person.PersonDtos.NameDto;
import de.vornfahren.person.PersonDtos.PersonSummaryDto;

public final class PersonMapper {
    private PersonMapper() {
    }

    public static PersonSummaryDto toSummary(Person p) {
        return new PersonSummaryDto(p.getId(), p.getTreeId(), p.getDisplayName(), p.getSex(), p.getBirthOriginal(),
                p.getBirthYearFrom(), p.getBirthPlace(), p.getDeathOriginal(), p.getDeathYearFrom(), p.getDeathPlace());
    }

    public static NameDto toNameDto(PersonName n) {
        return new NameDto(n.getId(), n.getNameType(), n.getNameType().label(), n.getGiven(), n.getSurname(), n.getPrefix(),
                n.getSuffix(), n.getNickname(), n.getOriginalText(), n.isPrimary(), n.getNote());
    }
}
