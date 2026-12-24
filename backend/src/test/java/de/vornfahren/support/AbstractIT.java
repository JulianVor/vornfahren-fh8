package de.vornfahren.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.vornfahren.account.AccountPrincipal;
import java.util.UUID;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Basis fuer Integrationstests: echte PostgreSQL-Datenbank per Testcontainers (ein Container fuer alle Tests),
 * Flyway-Migrationen laufen wie in Produktion. Jeder Test legt einen eigenen Stammbaum an und ist damit isoliert.
 * Alle Aufrufe ueber {@code mvc} geschehen als angemeldetes Testkonto; die Zugriffsregeln selbst prueft AccessIT.
 */
@SpringBootTest(properties = "vornfahren.gov.mode=none")   // Tests nutzen nie den echten GOV; Mock-Adapter per @Primary
@AutoConfigureMockMvc
@Import(AbstractIT.SignedIn.class)
public abstract class AbstractIT {

    public static final AccountPrincipal TEST_ACCOUNT = new AccountPrincipal(
            UUID.fromString("00000000-0000-4000-8000-000000000001"), "test@vornfahren.test", "Testkonto", "ohne");

    @TestConfiguration
    static class SignedIn {
        @Bean
        MockMvcBuilderCustomizer signedInAsTestAccount(JdbcClient jdbc) {
            return builder -> builder.defaultRequest(get("/").with(request -> {
                jdbc.sql("INSERT INTO accounts (id, email, display_name, password_hash) VALUES (:id, :email, :name, :hash) "
                                + "ON CONFLICT DO NOTHING")
                        .param("id", TEST_ACCOUNT.id()).param("email", TEST_ACCOUNT.email())
                        .param("name", TEST_ACCOUNT.name()).param("hash", TEST_ACCOUNT.passwordHash()).update();
                return SecurityMockMvcRequestPostProcessors.user(TEST_ACCOUNT).postProcessRequest(request);
            }).with(SecurityMockMvcRequestPostProcessors.csrf()));
        }
    }

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    private static final java.nio.file.Path STORAGE;

    static {
        POSTGRES.start();
        try {
            STORAGE = java.nio.file.Files.createTempDirectory("vornfahren-test");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("vornfahren.storage.import-dir", () -> STORAGE.resolve("imports").toString());
        r.add("vornfahren.storage.media-dir", () -> STORAGE.resolve("media").toString());
    }

    @Autowired
    protected MockMvc mvc;

    // ------------------------------------------------------------------ HTTP-Hilfen

    protected String postJson(String url, String json, HttpStatus expected) throws Exception {
        return body(mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json)), expected);
    }

    protected String postJson(String url, String json) throws Exception {
        return postJson(url, json, HttpStatus.CREATED);
    }

    protected String putJson(String url, String json) throws Exception {
        return body(mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(json)), HttpStatus.OK);
    }

    protected String getJson(String url) throws Exception {
        return body(mvc.perform(get(url)), HttpStatus.OK);
    }

    protected String getJson(String url, HttpStatus expected) throws Exception {
        return body(mvc.perform(get(url)), expected);
    }

    protected void deleteOk(String url) throws Exception {
        mvc.perform(delete(url)).andExpect(status().is2xxSuccessful());
    }

    private String body(ResultActions r, HttpStatus expected) throws Exception {
        var res = r.andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        String content = res.getContentAsString();
        if (res.getStatus() != expected.value()) {
            throw new AssertionError("Erwartet HTTP " + expected.value() + " aber " + res.getStatus() + ": " + content);
        }
        return content;
    }

    protected static Object json(String body, String path) {
        return JsonPath.read(body, path);
    }

    protected static <T> java.util.List<T> jsonList(String body, String path) {
        return JsonPath.read(body, path);
    }

    /** UUID aus einem Pfad; liefert der Pfad eine Trefferliste (Filter), wird das erste Element genommen. */
    protected static UUID uuid(String body, String path) {
        Object v = JsonPath.read(body, path);
        if (v instanceof java.util.List<?> l) {
            v = l.get(0);
        }
        return UUID.fromString(v.toString());
    }

    // ------------------------------------------------------------------ Plugin

    @Autowired
    private JdbcClient pluginJdbc;

    /** Senden wie das Plugin: mit einem Schluessel des Testkontos. */
    protected org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder pluginSync(String path) throws Exception {
        mvc.perform(get("/api/auth/status"));   // legt das Testkonto an
        String key = "test-" + UUID.randomUUID();
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        pluginJdbc.sql("INSERT INTO plugin_keys (id, account_id, name, token_hash) VALUES (:id, :account, 'Test', :hash)")
                .param("id", UUID.randomUUID()).param("account", TEST_ACCOUNT.id()).param("hash", hash).update();
        return post("/api/fh/sync").queryParam("path", path).header("Authorization", "Bearer " + key)
                .contentType(MediaType.APPLICATION_OCTET_STREAM);
    }

    // ------------------------------------------------------------------ GEDCOM-Hilfen

    protected String uploadGedcom(UUID treeId, String fileName, byte[] content) throws Exception {
        var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/gedcom/imports")
                .file(new org.springframework.mock.web.MockMultipartFile("file", fileName, "text/plain", content));
        if (treeId != null) {
            req.param("treeId", treeId.toString());
        } else {
            req.param("newTreeName", "Neuer Baum " + UUID.randomUUID());
        }
        return body(mvc.perform(req), HttpStatus.CREATED);
    }

    protected String confirmImport(UUID importId, boolean acknowledge, HttpStatus expected) throws Exception {
        return body(mvc.perform(post("/api/gedcom/imports/" + importId + "/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("{\"acknowledgeDuplicates\":" + acknowledge + "}")), expected);
    }

    protected byte[] exportGedcom(UUID treeId) throws Exception {
        var started = mvc.perform(get("/api/gedcom/exports/" + treeId))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(started))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }

    // ------------------------------------------------------------------ Fachliche Hilfen

    protected UUID newTree(String name) throws Exception {
        return uuid(postJson("/api/trees", "{\"name\":\"" + name + "\"}"), "$.id");
    }

    /** Legt eine Person an. birth/death sind Datumstexte oder null. */
    protected UUID newPerson(UUID treeId, String given, String surname, String sex, String birth, String death) throws Exception {
        StringBuilder sb = new StringBuilder("{\"treeId\":\"" + treeId + "\",\"sex\":\"" + sex + "\",\"names\":[{\"type\":\"BIRTH\",\"given\":\""
                + given + "\",\"surname\":\"" + surname + "\",\"primary\":true}]");
        if (birth != null) {
            sb.append(",\"birth\":{\"date\":\"").append(birth).append("\"}");
        }
        if (death != null) {
            sb.append(",\"death\":{\"date\":\"").append(death).append("\"}");
        }
        sb.append("}");
        return uuid(postJson("/api/persons", sb.toString()), "$.summary.id");
    }
}
