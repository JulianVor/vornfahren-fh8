package de.vornfahren.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import de.vornfahren.support.AbstractIT;
import jakarta.servlet.http.Cookie;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * Wer darf was: ohne Anmeldung nichts, Fremde sehen nicht einmal, dass es etwas gibt, Familienmitglieder lesen nur.
 * Die Aufrufe laufen ueber {@code plain}, das anders als {@code mvc} niemanden von selbst anmeldet.
 */
class AccessIT extends AbstractIT {

    private static final String PASSWORD = "ein-langes-testpasswort";

    @Autowired
    WebApplicationContext context;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    AccountService accounts;

    MockMvc plain;
    UUID tree;
    UUID person;

    @BeforeEach
    void ownTreeOfTheTestAccount() throws Exception {
        plain = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        tree = newTree("Zugriff " + UUID.randomUUID());
        person = newPerson(tree, "Anna", "Muster", "FEMALE", "1900", null);
    }

    private AccountPrincipal account() {
        return accounts.create(UUID.randomUUID() + "@vornfahren.test", "Jemand", PASSWORD);
    }

    private AccountPrincipal member() throws Exception {
        AccountPrincipal account = account();
        jdbc.sql("INSERT INTO tree_members (tree_id, account_id, role) VALUES (:tree, :account, 'MEMBER')")
                .param("tree", tree).param("account", account.id()).update();
        return account;
    }

    /** Aufruf als dieses Konto; gibt den Status zurueck. */
    private int as(AccountPrincipal who, MockHttpServletRequestBuilder request) throws Exception {
        return call(who, request).getResponse().getStatus();
    }

    private MvcResult call(AccountPrincipal who, MockHttpServletRequestBuilder request) throws Exception {
        return plain.perform(request.with(user(who)).with(csrf())).andReturn();
    }

    private static MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, String json) {
        return request.contentType(MediaType.APPLICATION_JSON).content(json);
    }

    private List<String> reads() {
        return List.of(
                "/api/trees/" + tree,
                "/api/trees/" + tree + "/ancestors?personId=" + person,
                "/api/trees/" + tree + "/selection?persons=" + person,
                "/api/trees/" + tree + "/surnames",
                "/api/trees/" + tree + "/map/events",
                "/api/trees/" + tree + "/relationship?from=" + person + "&to=" + person,
                "/api/persons?treeId=" + tree,
                "/api/persons/recent?treeId=" + tree,
                "/api/persons/" + person,
                "/api/persons/" + person + "/events",
                "/api/persons/" + person + "/relatives",
                "/api/persons/" + person + "/media",
                "/api/persons/" + person + "/associations",
                "/api/persons/" + person + "/life-journey",
                "/api/places?treeId=" + tree,
                "/api/places/overview?treeId=" + tree,
                "/api/sources?treeId=" + tree);
    }

    private List<String> ownerReads() {
        return List.of(
                "/api/gov/review/summary?treeId=" + tree,
                "/api/gov/review?treeId=" + tree + "&tab=AMBIGUOUS",
                "/api/gov/bulk/latest?treeId=" + tree,
                "/api/fh/gov-takeover?treeId=" + tree,
                "/api/trees/" + tree + "/members",
                "/api/trees/" + tree + "/invitations");
    }

    private List<MockHttpServletRequestBuilder> ownerWrites() {
        return List.of(
                body(put("/api/trees/" + tree), "{\"name\":\"Umbenannt\"}"),
                delete("/api/trees/" + tree),
                body(post("/api/trees/" + tree + "/surnames/decisions"), "{\"name\":\"Muster\",\"others\":[\"Mustermann\"],\"same\":true}"),
                delete("/api/trees/" + tree + "/surnames/decisions?a=Muster&b=Mustermann"),
                body(post("/api/gov/bulk"), "{\"treeId\":\"" + tree + "\"}"),
                body(post("/api/gov/unlink"), "{\"treeId\":\"" + tree + "\"}"),
                body(post("/api/gov/reclassify"), "{\"treeId\":\"" + tree + "\"}"),
                post("/api/gov/review/unlink-flagged?treeId=" + tree),
                body(post("/api/fh/gov-takeover"), "{\"treeId\":\"" + tree + "\"}"),
                body(post("/api/media/link-folder"), "{\"treeId\":\"" + tree + "\",\"folder\":\"C:/\"}"),
                body(post("/api/trees/" + tree + "/invitations"), "{\"name\":\"Oma\"}"),
                delete("/api/trees/" + tree + "/members/" + UUID.randomUUID()));
    }

    @Test
    void nothingWithoutSigningIn() throws Exception {
        for (String url : reads()) {
            assertThat(plain.perform(get(url)).andReturn().getResponse().getStatus()).as(url).isEqualTo(401);
        }
        assertThat(plain.perform(get("/api/trees")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(plain.perform(get("/v3/api-docs")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(plain.perform(get("/api/auth/status")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void writesNeedTheCsrfToken() throws Exception {
        var request = body(put("/api/trees/" + tree), "{\"name\":\"Fremd gesteuert\"}");
        assertThat(plain.perform(request.with(user(TEST_ACCOUNT))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(json(getJson("/api/trees/" + tree), "$.name")).isNotEqualTo("Fremd gesteuert");
    }

    @Test
    void strangersGetNotFound() throws Exception {
        AccountPrincipal stranger = account();
        for (String url : reads()) {
            assertThat(as(TEST_ACCOUNT, get(url))).as("Besitzer " + url).isEqualTo(200);
            assertThat(as(stranger, get(url))).as("Fremder " + url).isEqualTo(404);
        }
        for (String url : ownerReads()) {
            assertThat(as(stranger, get(url))).as("Fremder " + url).isEqualTo(404);
        }
        for (var write : ownerWrites()) {
            var result = call(stranger, write);
            assertThat(result.getResponse().getStatus()).as("Fremder " + result.getRequest().getRequestURI()).isEqualTo(404);
        }
        assertThat(call(stranger, get("/api/trees")).getResponse().getContentAsString()).isEqualTo("[]");
        assertThat(json(getJson("/api/trees/" + tree), "$.stats.persons")).isEqualTo(1);
    }

    @Test
    void membersReadButDoNotChange() throws Exception {
        AccountPrincipal member = member();
        for (String url : reads()) {
            assertThat(as(member, get(url))).as(url).isEqualTo(200);
        }
        for (String url : ownerReads()) {
            assertThat(as(member, get(url))).as(url).isEqualTo(403);
        }
        for (var write : ownerWrites()) {
            var result = call(member, write);
            assertThat(result.getResponse().getStatus()).as(result.getRequest().getRequestURI()).isEqualTo(403);
        }
        assertThat(as(member, body(post("/api/fh/sync-file"), "{\"path\":\"C:/x.fh_data/x.ged\"}"))).isEqualTo(403);
        assertThat(call(member, get("/api/trees")).getResponse().getContentAsString()).contains("\"role\":\"MEMBER\"");
    }

    @Test
    void everyMemberHasTheirOwnRootPerson() throws Exception {
        UUID other = newPerson(tree, "Bernd", "Muster", "MALE", "1930", null);
        putJson("/api/trees/" + tree + "/root-person", "{\"personId\":\"" + person + "\"}");
        AccountPrincipal member = member();
        assertThat(call(member, get("/api/trees/" + tree)).getResponse().getContentAsString())
                .contains("\"rootPersonId\":\"" + person + "\"");

        assertThat(as(member, body(put("/api/trees/" + tree + "/root-person"), "{\"personId\":\"" + other + "\"}"))).isEqualTo(200);

        assertThat(call(member, get("/api/trees/" + tree)).getResponse().getContentAsString())
                .contains("\"rootPersonId\":\"" + other + "\"");
        assertThat(uuid(getJson("/api/trees/" + tree), "$.rootPersonId")).isEqualTo(person);
    }

    @Test
    void foreignIdsCannotBeSmuggledIn() throws Exception {
        AccountPrincipal attacker = account();
        call(attacker, get("/api/trees"));
        UUID own = UUID.randomUUID();
        jdbc.sql("INSERT INTO trees (id, name) VALUES (:id, 'Eigener')").param("id", own).update();
        jdbc.sql("INSERT INTO tree_members (tree_id, account_id, role) VALUES (:tree, :account, 'OWNER')")
                .param("tree", own).param("account", attacker.id()).update();
        UUID place = UUID.randomUUID();
        jdbc.sql("INSERT INTO places (id, tree_id) VALUES (:id, :tree)").param("id", place).param("tree", tree).update();
        String base64 = Base64.getEncoder().encodeToString(ByteBuffer.allocate(16)
                .putLong(place.getMostSignificantBits()).putLong(place.getLeastSignificantBits()).array());

        // eigener Stammbaum, fremde Person bzw. fremder Ort
        assertThat(as(attacker, get("/api/trees/" + own + "/ancestors?personId=" + person))).isEqualTo(404);
        assertThat(as(attacker, body(post("/api/gov/unlink"), "{\"treeId\":\"" + own + "\",\"placeId\":\"" + place + "\"}")))
                .isEqualTo(404);
        // andere Schreibweise derselben Kennung, die der Server ebenfalls versteht
        assertThat(as(attacker, body(post("/api/gov/unlink"), "{\"treeId\":\"" + own + "\",\"placeId\":\"" + base64 + "\"}")))
                .isEqualTo(404);
        assertThat(as(attacker, get("/api/persons/ " + person + " "))).isEqualTo(404);
    }

    @Test
    void invitationLinkWorksOnce() throws Exception {
        String invitation = postJson("/api/trees/" + tree + "/invitations", "{\"name\":\"Oma\"}");
        String token = (String) json(invitation, "$.token");
        String email = UUID.randomUUID() + "@vornfahren.test";

        var info = plain.perform(body(post("/api/auth/invitation"), "{\"token\":\"" + token + "\"}").with(csrf()))
                .andReturn().getResponse();
        assertThat(info.getStatus()).isEqualTo(200);
        assertThat(info.getContentAsString()).contains("Oma");

        var accepted = plain.perform(body(post("/api/auth/invitation/accept"), "{\"token\":\"" + token + "\",\"email\":\"" + email
                + "\",\"name\":\"Oma\",\"password\":\"" + PASSWORD + "\"}").with(csrf())).andReturn();
        assertThat(accepted.getResponse().getStatus()).isEqualTo(200);
        var session = (MockHttpSession) accepted.getRequest().getSession(false);
        assertThat(plain.perform(get("/api/persons/" + person).session(session)).andReturn().getResponse().getStatus()).isEqualTo(200);

        assertThat(as(account(), body(post("/api/auth/invitation/accept"), "{\"token\":\"" + token + "\"}"))).isEqualTo(422);
        assertThat(jsonList(getJson("/api/trees/" + tree + "/members"), "$[?(@.role=='MEMBER')].name")).containsExactly("Oma");
        assertThat(jsonList(getJson("/api/trees/" + tree + "/invitations"), "$")).isEmpty();

        // Zugang entziehen: das Konto hat dann keinen Stammbaum mehr und verschwindet
        UUID accountId = accounts.findByEmail(email).orElseThrow().id();
        deleteOk("/api/trees/" + tree + "/members/" + accountId);
        assertThat(accounts.findByEmail(email)).isEmpty();
        assertThat(plain.perform(get("/api/persons/" + person).session(session)).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void expiredAndRevokedInvitationsAreRefused() throws Exception {
        String expired = postJson("/api/trees/" + tree + "/invitations", "{\"name\":\"Alt\"}");
        jdbc.sql("UPDATE invitations SET expires_at = now() - interval '1 minute' WHERE id = :id").param("id", uuid(expired, "$.id")).update();
        String revoked = postJson("/api/trees/" + tree + "/invitations", "{\"name\":\"Zurueck\"}");
        deleteOk("/api/trees/" + tree + "/invitations/" + uuid(revoked, "$.id"));

        for (String invitation : List.of(expired, revoked)) {
            assertThat(as(account(), body(post("/api/auth/invitation/accept"), "{\"token\":\"" + json(invitation, "$.token") + "\"}")))
                    .isEqualTo(422);
        }
    }

    @Test
    void anExistingAccountNeedsItsPasswordToAccept() throws Exception {
        AccountPrincipal known = account();
        String token = (String) json(postJson("/api/trees/" + tree + "/invitations", "{\"name\":\"Onkel\"}"), "$.token");
        String accept = "{\"token\":\"" + token + "\",\"email\":\"" + known.email() + "\",\"password\":\"%s\"}";

        assertThat(plain.perform(body(post("/api/auth/invitation/accept"), accept.formatted("falsches-passwort")).with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(plain.perform(body(post("/api/auth/invitation/accept"), accept.formatted(PASSWORD)).with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(as(known, get("/api/persons/" + person))).isEqualTo(200);
    }

    @Test
    void signingInStaysValidAcrossRestartsAndGuessingIsSlowedDown() throws Exception {
        AccountPrincipal who = member();
        var response = plain.perform(body(post("/api/auth/login"), login(who.email(), PASSWORD)).with(csrf())).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        Cookie remember = response.getCookie("VFREMEMBER");
        assertThat(remember).isNotNull();
        assertThat(remember.isHttpOnly()).isTrue();
        // ohne Sitzung, wie nach einem Neustart
        assertThat(plain.perform(get("/api/persons/" + person).cookie(remember)).andReturn().getResponse().getStatus()).isEqualTo(200);

        for (int i = 0; i < 5; i++) {
            assertThat(plain.perform(body(post("/api/auth/login"), login(who.email(), "falsches-passwort")).with(csrf()))
                    .andReturn().getResponse().getStatus()).isEqualTo(401);
        }
        assertThat(plain.perform(body(post("/api/auth/login"), login(who.email(), PASSWORD)).with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    void changingThePasswordEndsOldRememberedLogins() throws Exception {
        AccountPrincipal who = member();
        Cookie remember = plain.perform(body(post("/api/auth/login"), login(who.email(), PASSWORD)).with(csrf()))
                .andReturn().getResponse().getCookie("VFREMEMBER");

        assertThat(as(who, body(post("/api/auth/password"), "{\"current\":\"falsch-falsch\",\"password\":\"neues-langes-passwort\"}")))
                .isEqualTo(422);
        assertThat(as(who, body(post("/api/auth/password"), "{\"current\":\"" + PASSWORD + "\",\"password\":\"kurz\"}")))
                .isEqualTo(422);
        assertThat(as(who, body(post("/api/auth/password"), "{\"current\":\"" + PASSWORD + "\",\"password\":\"neues-langes-passwort\"}")))
                .isEqualTo(204);

        assertThat(plain.perform(get("/api/persons/" + person).cookie(remember)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(plain.perform(body(post("/api/auth/login"), login(who.email(), "neues-langes-passwort")).with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void filesOnlyOnTheSameComputer() throws Exception {
        String sync = "{\"path\":\"C:/fehlt/x.fh_data/x.ged\"}";
        // am Rechner selbst kommt die Anfrage durch (die Datei gibt es nur nicht)
        assertThat(as(TEST_ACCOUNT, body(post("/api/fh/sync-file"), sync))).isEqualTo(422);
        assertThat(as(TEST_ACCOUNT, body(post("/api/fh/sync-file"), sync).header("X-Forwarded-For", "192.168.1.20"))).isEqualTo(403);
        assertThat(as(TEST_ACCOUNT, body(post("/api/fh/sync-file"), sync).with(r -> {
            r.setRemoteAddr("192.168.1.20");
            return r;
        }))).isEqualTo(403);
        // fremder Name in der Adresse, der auf diesen Rechner zeigt
        assertThat(as(TEST_ACCOUNT, body(post("/api/fh/sync-file"), sync).with(r -> {
            r.setServerName("boese.example");
            return r;
        }))).isEqualTo(403);
    }

    /** In einer Transaktion, die zurückgerollt wird: die anderen Tests brauchen ihre Konten noch. */
    @Test
    @Transactional
    void theFirstAccountTakesOverExistingTrees() throws Exception {
        jdbc.sql("DELETE FROM accounts").update();
        assertThat(plain.perform(get("/api/auth/status")).andReturn().getResponse().getContentAsString())
                .contains("\"setupRequired\":true");
        String input = "{\"email\":\"erste@vornfahren.test\",\"name\":\"Erste\",\"password\":\"" + PASSWORD + "\"}";

        // von einem anderen Rechner nur mit Einrichtungscode, und keiner ist festgelegt
        assertThat(plain.perform(body(post("/api/auth/setup"), input).header("X-Forwarded-For", "192.168.1.20").with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        var done = plain.perform(body(post("/api/auth/setup"), input).with(csrf())).andReturn();
        assertThat(done.getResponse().getStatus()).isEqualTo(200);
        var session = (MockHttpSession) done.getRequest().getSession(false);
        assertThat(plain.perform(get("/api/trees/" + tree).session(session)).andReturn().getResponse().getContentAsString())
                .contains("\"role\":\"OWNER\"");
        assertThat(plain.perform(body(post("/api/auth/setup"), input.replace("erste", "zweite")).with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    private static String login(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    void unknownIdIsNotFoundEvenForTheOwner() throws Exception {
        getJson("/api/persons/" + UUID.randomUUID(), HttpStatus.NOT_FOUND);
    }
}
