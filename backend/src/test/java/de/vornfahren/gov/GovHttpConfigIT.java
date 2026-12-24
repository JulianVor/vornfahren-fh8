package de.vornfahren.gov;

import static org.assertj.core.api.Assertions.assertThat;

import de.vornfahren.gov.http.GovHttpGateway;
import de.vornfahren.support.AbstractIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** Die echte Konfiguration mit vornfahren.gov.mode=http startet und ersetzt den deaktivierten Standard-Adapter. */
@TestPropertySource(properties = "vornfahren.gov.mode=http")
class GovHttpConfigIT extends AbstractIT {

    @Autowired
    GovGateway gateway;

    @Test
    void httpModeWiresTheRealAdapter() throws Exception {
        assertThat(gateway).isInstanceOf(GovHttpGateway.class);
        assertThat(json(getJson("/api/gov/status"), "$.enabled")).isEqualTo(true);
    }
}
