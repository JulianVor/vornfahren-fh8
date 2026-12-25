package de.vornfahren.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import de.vornfahren.support.AbstractIT;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Nutzer: Wer den Einrichtungscode kennt, registriert sich selbst; jeder hat seine eigenen Stammbaeume, geteilt wird nichts.
 */
@TestPropertySource(properties = "vornfahren.auth.setup-code=code-nur-fuer-tests")
class UserIT extends AbstractIT {

    private static final String PASSWORD = "ein-langes-testpasswort";

    @Autowired
    WebApplicationContext context;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    AccountService accounts;

    MockMvc plain;
    AccountPrincipal admin = TEST_ACCOUNT;

    @BeforeEach
    void theTestAccountCameFirst() throws Exception {
        plain = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        getJson("/api/trees");
        jdbc.sql("UPDATE accounts SET created_at = '2000-01-01' WHERE id = :id").param("id", admin.id()).update();
    }

    private MockHttpServletResponse call(AccountPrincipal who, MockHttpServletRequestBuilder request) throws Exception {
        var response = plain.perform(request.with(user(who)).with(csrf())).andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        return response;
    }

    private static MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, String json) {
        return request.contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private static String email() {
        return UUID.randomUUID() + "@vornfahren.test";
    }

    /** Registrieren wie von einem anderen Rechner; jede Adresse hat ihre eigene Bremse. */
    private int register(String email, String code, String from) throws Exception {
        return plain.perform(body(post("/api/auth/register"), "{\"email\":\"" + email + "\",\"name\":\"Forscher\",\"password\":\""
                + PASSWORD + "\",\"code\":\"" + code + "\"}").header("X-Forwarded-For", from).with(r -> {
                    r.setRemoteAddr(from);
                    return r;
                }).with(csrf())).andReturn().getResponse().getStatus();
    }

    private AccountPrincipal newUser() throws Exception {
        String email = email();
        assertThat(register(email, "code-nur-fuer-tests", "10.0.0.1")).isEqualTo(200);
        return accounts.findByEmail(email).orElseThrow();
    }

    /** Verbinden wie das Plugin, erlaubt von diesem Konto; gibt den Schluessel zurueck. */
    private String connect(AccountPrincipal who) throws Exception {
        String started = plain.perform(post("/api/fh/connect")).andReturn().getResponse().getContentAsString();
        assertThat(call(who, post("/api/fh/connect/" + json(started, "$.code") + "/approve")).getStatus()).isEqualTo(204);
        String key = plain.perform(post("/api/fh/connect/key").header("X-Vornfahren-Device", (String) json(started, "$.device")))
                .andReturn().getResponse().getContentAsString();
        return (String) json(key, "$.key");
    }

    private int send(String key, String project) throws Exception {
        String ged = "0 HEAD\r\n1 SOUR FAMILY_HISTORIAN\r\n1 CHAR UTF-8\r\n0 @I1@ INDI\r\n1 NAME Kim /Zweig/\r\n0 TRLR\r\n";
        return plain.perform(post("/api/fh/sync").queryParam("path", project + ".fh_data/" + project + ".ged")
                .header("Authorization", "Bearer " + key).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .content(ged.getBytes(StandardCharsets.UTF_8))).andReturn().getResponse().getStatus();
    }

    private UUID treeOf(AccountPrincipal who) {
        return jdbc.sql("SELECT tree_id FROM tree_owners WHERE account_id = :account").param("account", who.id())
                .query((rs, i) -> rs.getObject("tree_id", UUID.class)).single();
    }

    private boolean exists(String table, UUID id) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE id = :id").param("id", id).query(Long.class).single() > 0;
    }

    @Test
    void onlyTheFirstAccountManagesUsers() throws Exception {
        AccountPrincipal other = newUser();
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                get("/api/users"), delete("/api/users/" + admin.id())}) {
            assertThat(call(other, request).getStatus()).isEqualTo(403);
        }
        assertThat(plain.perform(get("/api/users")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(call(admin, get("/api/users")).getContentAsString()).contains(other.email());
        assertThat(call(other, get("/api/auth/status")).getContentAsString()).contains("\"admin\":false");
        assertThat(call(admin, get("/api/auth/status")).getContentAsString()).contains("\"admin\":true");
    }

    @Test
    void aNewUserSyncsAnOwnTreeThatNobodyElseSees() throws Exception {
        UUID mine = newTree("Meiner " + UUID.randomUUID());
        AccountPrincipal other = newUser();
        assertThat(call(other, get("/api/trees")).getContentAsString()).isEqualTo("[]");

        assertThat(send(connect(other), "Fremd " + UUID.randomUUID())).isEqualTo(200);
        UUID theirs = treeOf(other);

        assertThat(call(other, get("/api/trees/" + theirs)).getStatus()).isEqualTo(200);
        assertThat(call(other, get("/api/trees/" + mine)).getStatus()).isEqualTo(404);
        assertThat(call(admin, get("/api/trees/" + theirs)).getStatus()).isEqualTo(404);
        assertThat(call(admin, get("/api/trees")).getContentAsString()).doesNotContain(theirs.toString());
    }

    @Test
    void registeringNeedsTheCodeAndAnUnusedAddress() throws Exception {
        String email = email();
        assertThat(register(email, "", "10.0.0.2")).isEqualTo(403);
        assertThat(register(email, "falsch", "10.0.0.2")).isEqualTo(403);
        assertThat(accounts.findByEmail(email)).isEmpty();
        assertThat(register(email, "code-nur-fuer-tests", "10.0.0.2")).isEqualTo(200);
        assertThat(register(email, "code-nur-fuer-tests", "10.0.0.2")).isEqualTo(422);
    }

    @Test
    void guessingTheCodeIsSlowedDown() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(register(email(), "geraten-" + i, "10.0.0.3")).isEqualTo(403);
        }
        assertThat(register(email(), "code-nur-fuer-tests", "10.0.0.3")).isEqualTo(429);
        assertThat(register(email(), "code-nur-fuer-tests", "10.0.0.4")).isEqualTo(200);
    }

    @Test
    void removingAUserTakesTheirTreesAndKeysAlong() throws Exception {
        UUID mine = newTree("Bleibt " + UUID.randomUUID());
        AccountPrincipal other = newUser();
        String key = connect(other);
        assertThat(send(key, "Weg " + UUID.randomUUID())).isEqualTo(200);
        UUID theirs = treeOf(other);

        assertThat(call(admin, delete("/api/users/" + admin.id())).getStatus()).isEqualTo(422);
        assertThat(call(admin, delete("/api/users/" + other.id())).getStatus()).isEqualTo(204);

        assertThat(exists("accounts", other.id())).isFalse();
        assertThat(exists("trees", theirs)).isFalse();
        assertThat(exists("trees", mine)).isTrue();
        assertThat(send(key, "Weg " + UUID.randomUUID())).isNotEqualTo(200);
    }

    @Test
    void thePluginCanBeDownloaded() throws Exception {
        var response = call(admin, get("/api/fh/plugin"));
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Content-Disposition")).contains("attachment", ".fh_lua");
        assertThat(response.getContentAsString()).contains("/api/fh/sync");
    }
}
