package de.vornfahren.common.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.vornfahren.support.AbstractIT;
import org.junit.jupiter.api.Test;

/** Andere Programme fragen den Port gelegentlich ab; das ist kein Fehler der Anwendung. */
class UnknownAddressIT extends AbstractIT {

    @Test
    void unknownAddressIsNotFoundInsteadOfInternalError() throws Exception {
        mvc.perform(get("/gibt/es/nicht")).andExpect(status().isNotFound());
    }

    @Test
    void unknownActionIsNotAllowedInsteadOfInternalError() throws Exception {
        mvc.perform(delete("/api/trees")).andExpect(status().isMethodNotAllowed());
    }
}
