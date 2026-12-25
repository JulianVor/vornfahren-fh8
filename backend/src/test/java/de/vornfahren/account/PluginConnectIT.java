package de.vornfahren.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** Verbinden des Family-Historian-Plugins: von einem fremden Rechner, ohne Sitzung, bis zum Senden mit dem Schluessel. */
class PluginConnectIT extends AbstractIT {

    @Autowired
    WebApplicationContext context;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    AccountService accounts;
    @Autowired
    de.vornfahren.fh.SyncProgress running;

    MockMvc plain;
    AccountPrincipal owner;

    @BeforeEach
    void anOwner() throws Exception {
        plain = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        owner = account();
        owns(newTree("Plugin " + UUID.randomUUID()), owner);
    }

    private AccountPrincipal account() {
        return accounts.create(UUID.randomUUID() + "@vornfahren.test", "Jemand", "ein-langes-testpasswort");
    }

    /** Der Baum gehoert zunaechst dem Testkonto, das ihn angelegt hat; jeder Baum hat genau einen Besitzer. */
    private void owns(UUID tree, AccountPrincipal who) {
        jdbc.sql("UPDATE tree_owners SET account_id = :account WHERE tree_id = :tree")
                .param("tree", tree).param("account", who.id()).update();
    }

    /** Wie das Plugin: kein Konto, keine CSRF-Kennung, nicht vom selben Rechner. */
    private MockHttpServletResponse remote(MockHttpServletRequestBuilder request) throws Exception {
        var response = plain.perform(request.header("X-Forwarded-For", "192.168.1.20")).andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        return response;
    }

    private MockHttpServletResponse as(AccountPrincipal who, MockHttpServletRequestBuilder request) throws Exception {
        var response = plain.perform(request.with(user(who)).with(csrf())).andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        return response;
    }

    private static String read(MockHttpServletResponse response, String path) throws Exception {
        return JsonPath.read(response.getContentAsString(), path);
    }

    private MockHttpServletResponse collect(String device) throws Exception {
        return remote(post("/api/fh/connect/key").header("X-Vornfahren-Device", device));
    }

    /** Ganzer Ablauf; gibt den Schluessel zurueck. */
    private String connect(AccountPrincipal who) throws Exception {
        var started = remote(post("/api/fh/connect?name=WOHNZIMMER-PC"));
        assertThat(as(who, post("/api/fh/connect/" + read(started, "$.code") + "/approve")).getStatus()).isEqualTo(204);
        return read(collect(read(started, "$.device")), "$.key");
    }

    private static MockHttpServletRequestBuilder send(String key, String project, byte[] content) {
        return post("/api/fh/sync").queryParam("path", "C:\\Daten\\" + project + ".fh_data\\" + project + ".ged")
                .header("Authorization", "Bearer " + key).header("Content-Transfer-Encoding", "base64")
                .contentType(MediaType.TEXT_PLAIN).content(Base64.getEncoder().encode(content));
    }

    private static byte[] gedcom(String name) {
        return ("\uFEFF0 HEAD\n1 SOUR FAMILY_HISTORIAN\n1 CHAR UTF-8\n0 @I1@ INDI\n1 NAME " + name + " /Müller/\n0 TRLR\n")
                .getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void theOwnerAllowsAndThePluginGetsItsKeyOnce() throws Exception {
        var started = remote(post("/api/fh/connect?name=WOHNZIMMER-PC"));
        assertThat(started.getStatus()).isEqualTo(200);
        String code = read(started, "$.code");
        String device = read(started, "$.device");
        assertThat(code).matches("[A-Z2-9]{4}-[A-Z2-9]{4}");
        assertThat(collect(device).getStatus()).isEqualTo(202);

        // ansehen und erlauben nur angemeldet, erlauben nur mit CSRF-Kennung
        assertThat(remote(get("/api/fh/connect/" + code)).getStatus()).isEqualTo(401);
        assertThat(plain.perform(post("/api/fh/connect/" + code + "/approve").with(user(owner))).andReturn().getResponse()
                .getStatus()).isEqualTo(403);
        var seen = as(owner, get("/api/fh/connect/" + code.toLowerCase()));
        assertThat(read(seen, "$.name")).isEqualTo("WOHNZIMMER-PC");
        assertThat(collect(device).getStatus()).isEqualTo(202);

        assertThat(as(owner, post("/api/fh/connect/" + code + "/approve")).getStatus()).isEqualTo(204);
        assertThat(as(account(), post("/api/fh/connect/" + code + "/approve")).getStatus()).isEqualTo(403);
        var collected = collect(device);
        assertThat(collected.getStatus()).isEqualTo(200);
        assertThat(read(collected, "$.key")).hasSize(43);
        assertThat(collect(device).getStatus()).isEqualTo(404);
        assertThat(collect("geraten").getStatus()).isEqualTo(404);
        assertThat(as(owner, get("/api/fh/connect/" + code)).getStatus()).isEqualTo(404);
        // gespeichert wird nur die Pruefsumme
        assertThat(jdbc.sql("SELECT count(*) FROM plugin_keys WHERE token_hash = :key").param("key", read(collected, "$.key"))
                .query(Integer.class).single()).isZero();
    }

    @Test
    void theKeyOnlySendsProjectData() throws Exception {
        String key = connect(owner);
        String project = "Familie " + UUID.randomUUID();

        var sent = remote(send(key, project, gedcom("Jürgen")));
        assertThat(sent.getStatus()).as(sent.getContentAsString()).isEqualTo(200);
        UUID tree = UUID.fromString(read(sent, "$.mirror.treeId"));
        assertThat(jdbc.sql("SELECT account_id FROM tree_owners WHERE tree_id = :tree").param("tree", tree)
                .query((rs, i) -> rs.getObject("account_id", UUID.class)).single()).isEqualTo(owner.id());
        assertThat(jdbc.sql("SELECT n.given FROM person_names n JOIN persons p ON p.id = n.person_id WHERE p.tree_id = :tree")
                .param("tree", tree).query(String.class).single()).isEqualTo("Jürgen");
        // derselbe Stand noch einmal: nichts neu aufgebaut
        assertThat(remote(send(key, project, gedcom("Jürgen"))).getContentAsString()).contains("\"changed\":false");

        // ueberall sonst gilt der Schluessel nichts
        for (String url : List.of("/api/trees", "/api/trees/" + tree, "/api/fh/keys", "/api/fh/mirrors")) {
            assertThat(remote(get(url).header("Authorization", "Bearer " + key)).getStatus()).as(url).isEqualTo(401);
        }
        assertThat(remote(delete("/api/trees/" + tree).header("Authorization", "Bearer " + key)).getStatus()).isIn(401, 403);

        var refused = remote(send(key, project, "kein GEDCOM, mit Umlaut ü".getBytes(StandardCharsets.UTF_8)));
        assertThat(refused.getStatus()).isEqualTo(422);
        assertThat(refused.getHeader("X-Vornfahren-Message")).isEqualTo("Das%20ist%20keine%20Datei%20aus%20Family%20Historian.");
    }

    @Test
    void thePluginMayAskHowFarItsSendingIs() throws Exception {
        String key = connect(owner);
        var progress = get("/api/fh/sync/progress");
        assertThat(remote(progress.header("Authorization", "Bearer " + key)).getStatus()).isEqualTo(204);
        try (var run = running.start(owner.id())) {
            run.upload(50, 200);
            var answer = remote(get("/api/fh/sync/progress").header("Authorization", "Bearer " + key));
            assertThat(answer.getContentAsString()).isEqualTo("{\"step\":\"UPLOAD\",\"percent\":25}");
            run.imported(60);
            assertThat(remote(get("/api/fh/sync/progress").header("Authorization", "Bearer " + key)).getContentAsString())
                    .isEqualTo("{\"step\":\"IMPORT\",\"percent\":60}");
            // ein anderes Konto sieht davon nichts
            String foreign = connect(account());
            assertThat(remote(get("/api/fh/sync/progress").header("Authorization", "Bearer " + foreign)).getStatus()).isEqualTo(204);
        }
        assertThat(remote(get("/api/fh/sync/progress").header("Authorization", "Bearer " + key)).getStatus()).isEqualTo(204);
        assertThat(remote(get("/api/fh/sync/progress")).getStatus()).isEqualTo(401);
    }

    @Test
    void withoutAValidKeyNothingIsAccepted() throws Exception {
        var nameless = post("/api/fh/sync?path=C:/x.fh_data/x.ged").contentType(MediaType.APPLICATION_OCTET_STREAM).content("x");
        // auch vom selben Rechner nicht mehr
        assertThat(plain.perform(nameless).andReturn().getResponse().getStatus()).isIn(401, 403);
        assertThat(plain.perform(nameless.with(csrf())).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(remote(send("falsch", "x", gedcom("A"))).getStatus()).isEqualTo(401);
        // eine Sitzung im Browser ersetzt den Schluessel nicht
        assertThat(as(owner, post("/api/fh/sync?path=C:/x.fh_data/x.ged").contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content("x")).getStatus()).isEqualTo(403);
    }

    @Test
    void theOwnerSeesAndRemovesOwnConnectionsOnly() throws Exception {
        String key = connect(owner);
        String id = read(as(owner, get("/api/fh/keys")), "$[0].id");
        AccountPrincipal other = account();
        owns(newTree("Anderer " + UUID.randomUUID()), other);
        assertThat(as(other, get("/api/fh/keys")).getContentAsString()).isEqualTo("[]");
        assertThat(as(other, delete("/api/fh/keys/" + id)).getStatus()).isEqualTo(404);
        assertThat(as(owner, delete("/api/fh/keys/" + id)).getStatus()).isEqualTo(204);
        assertThat(remote(send(key, "x", gedcom("A"))).getStatus()).isEqualTo(401);
    }
}
