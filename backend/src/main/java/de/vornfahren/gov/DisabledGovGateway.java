package de.vornfahren.gov;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Standard: GOV abgeschaltet. Alle Abrufe melden "nicht verfuegbar", der Cache bleibt nutzbar.
 * Ein echter Adapter (oder ein Test-Stub) wird als @Primary-Bean registriert und ersetzt diesen.
 */
@Component
public class DisabledGovGateway implements GovGateway {

    @Override
    public boolean isEnabled() {
        return false;
    }

    @Override
    public List<GovSearchHit> search(String name, int limit) {
        throw new GovUnavailableException("Die GOV-Anbindung ist nicht aktiviert (vornfahren.gov.mode=none).");
    }

    @Override
    public Optional<GovObject> fetch(String govId) {
        throw new GovUnavailableException("Die GOV-Anbindung ist nicht aktiviert (vornfahren.gov.mode=none).");
    }
}
