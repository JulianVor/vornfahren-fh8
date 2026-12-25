package de.vornfahren.fh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import de.vornfahren.account.AccountPrincipal;
import de.vornfahren.account.AccountService;
import de.vornfahren.support.AbstractIT;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Bilder und Dokumente vom Plugin, mit kleinen Grenzen, damit sie sich prüfen lassen. */
@TestPropertySource(properties = {"vornfahren.storage.files.per-file=1KB", "vornfahren.storage.files.per-account=2KB",
        "vornfahren.storage.files.min-free=1B"})
class FhFileIT extends AbstractIT {

    private static final String PHOTO = "Media\\Fotos\\Bäume, Łódź & Co.jpg";
    private static final String LETTER = "C:\\Scans\\Brief.pdf";
    private static final String PROGRAM = "Media\\tool.exe";

    @Autowired
    JdbcClient jdbc;
    @Autowired
    AccountService accounts;
    @Value("${vornfahren.storage.media-dir}")
    String mediaDir;

    AccountPrincipal me;
    String key;
    String project;

    @BeforeEach
    void aSyncedProject() throws Exception {
        // die Ablage wird nach Inhalt geteilt: frühere Tests dürfen nicht hineinspielen
        jdbc.sql("DELETE FROM fh_files").update();
        me = account();
        key = keyFor(me);
        String name = "Bilder" + UUID.randomUUID();
        project = "C:\\Daten\\" + name + ".fh_data\\" + name + ".ged";
        sync(key, project, PHOTO, LETTER, PROGRAM);
    }

    private AccountPrincipal account() {
        return accounts.create(UUID.randomUUID() + "@vornfahren.test", "Jemand", "ein-langes-testpasswort");
    }

    private String keyFor(AccountPrincipal who) throws Exception {
        String k = "test-" + UUID.randomUUID();
        jdbc.sql("INSERT INTO plugin_keys (id, account_id, name, token_hash) VALUES (:id, :account, 'Test', :hash)")
                .param("id", UUID.randomUUID()).param("account", who.id()).param("hash", hex(k.getBytes(StandardCharsets.UTF_8))).update();
        return k;
    }

    private static String hex(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(request).andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        return response;
    }

    private MockHttpServletRequestBuilder withKey(MockHttpServletRequestBuilder request, String k) {
        return request.header("Authorization", "Bearer " + k).header("X-Forwarded-For", "192.168.1.20");
    }

    private void sync(String k, String projectPath, String... files) throws Exception {
        StringBuilder ged = new StringBuilder("0 HEAD\n1 SOUR FAMILY_HISTORIAN\n1 CHAR UTF-8\n0 @I1@ INDI\n1 NAME Anna /Probe/\n");
        for (int i = 0; i < files.length; i++) {
            ged.append("1 OBJE @O").append(i).append("@\n");
        }
        for (int i = 0; i < files.length; i++) {
            ged.append("0 @O").append(i).append("@ OBJE\n1 FILE ").append(files[i]).append('\n');
        }
        ged.append("0 TRLR\n");
        var response = perform(withKey(post("/api/fh/sync").queryParam("path", projectPath)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(ged.toString().getBytes(StandardCharsets.UTF_8)), k));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
    }

    private MockHttpServletResponse upload(String k, String file, byte[] content) throws Exception {
        return perform(withKey(put("/api/fh/files").queryParam("project", project).queryParam("file", file)
                .queryParam("modified", "1700000000").content(content), k));
    }

    /** Pfad -> "Größe Änderungsstand", dazu unter "frei" die erste Zeile */
    private Map<String, String> listing(String k) throws Exception {
        var response = perform(withKey(get("/api/fh/files").queryParam("project", project), k));
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
        String[] lines = response.getContentAsString().split("\n");
        Map<String, String> found = new LinkedHashMap<>();
        found.put("frei", lines[0].replace('\t', ' '));
        for (int i = 1; i < lines.length; i++) {
            String[] part = lines[i].split("\t");
            assertThat(part[2]).matches("[A-Za-z0-9%._*-]+");
            found.put(URLDecoder.decode(part[2], StandardCharsets.UTF_8), part[0] + " " + part[1]);
        }
        return found;
    }

    private UUID mediaId(String file) {
        return jdbc.sql("SELECT m.id FROM media m JOIN tree_owners o ON o.tree_id = m.tree_id "
                        + "WHERE o.account_id = :account AND m.original_file_ref = :file")
                .param("account", me.id()).param("file", file).query((rs, i) -> rs.getObject("id", UUID.class)).single();
    }

    private MockHttpServletResponse open(AccountPrincipal who, UUID media) throws Exception {
        return perform(get("/api/media/" + media + "/file").with(user(who)));
    }

    private Path blob(byte[] content) throws Exception {
        String sha = hex(content);
        return Path.of(mediaDir, "blobs", sha.substring(0, 2), sha);
    }

    private long blobCount() throws IOException {
        try (var walk = Files.walk(Path.of(mediaDir, "blobs"))) {
            return walk.filter(Files::isRegularFile).count();
        }
    }

    private static byte[] bytes(int length, int fill) {
        byte[] content = new byte[length];
        java.util.Arrays.fill(content, (byte) fill);
        return content;
    }

    @Test
    void theListNamesWhatIsLinkedAndWhatIsMissing() throws Exception {
        assertThat(listing(key)).containsEntry("frei", "2048 1024").containsEntry(PHOTO, "-1 0").containsEntry(LETTER, "-1 0")
                .containsEntry(PROGRAM, "-2 0");

        assertThat(upload(key, PHOTO, bytes(600, 1)).getStatus()).isEqualTo(204);

        assertThat(listing(key)).containsEntry("frei", "1448 1024").containsEntry(PHOTO, "600 1700000000")
                .containsEntry(LETTER, "-1 0");
    }

    @Test
    void anUploadedFileIsShownOnlyToItsOwnerAndSurvivesTheNextSync() throws Exception {
        assertThat(upload(key, PHOTO, bytes(300, 2)).getStatus()).isEqualTo(204);

        var shown = open(me, mediaId(PHOTO));
        assertThat(shown.getStatus()).isEqualTo(200);
        assertThat(shown.getContentType()).startsWith("image/jpeg");
        assertThat(shown.getContentAsByteArray()).isEqualTo(bytes(300, 2));
        assertThat(open(account(), mediaId(PHOTO)).getStatus()).isEqualTo(404);

        sync(key, project, PHOTO, LETTER);
        assertThat(open(me, mediaId(PHOTO)).getContentAsByteArray()).isEqualTo(bytes(300, 2));
    }

    @Test
    void aPictureHasAThumbnailForItsOwnerWhichGoesWithTheTree() throws Exception {
        var image = new java.awt.image.BufferedImage(40, 30, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        byte[] photo = out.toByteArray();
        assertThat(upload(key, PHOTO, photo).getStatus()).isEqualTo(204);
        UUID media = mediaId(PHOTO);

        var thumbnail = perform(get("/api/media/" + media + "/thumbnail").with(user(me)));
        assertThat(thumbnail.getStatus()).isEqualTo(200);
        assertThat(thumbnail.getContentType()).startsWith("image/jpeg");
        assertThat(thumbnail.getHeader("Cache-Control")).contains("private").contains("max-age");
        assertThat(perform(get("/api/media/" + media + "/thumbnail").with(user(account()))).getStatus()).isEqualTo(404);
        assertThat(perform(get("/api/media/" + mediaId(LETTER) + "/thumbnail").with(user(me))).getStatus()).isEqualTo(404);

        String sha = hex(photo);
        Path kept = Path.of(mediaDir, "thumbs", sha.substring(0, 2), sha + ".jpg");
        assertThat(kept).exists();
        listing(key);
        assertThat(kept).as("wird mit dem Original aufgehoben").exists();

        UUID tree = jdbc.sql("SELECT tree_id FROM tree_owners WHERE account_id = :account").param("account", me.id())
                .query((rs, i) -> rs.getObject("tree_id", UUID.class)).single();
        assertThat(perform(delete("/api/trees/" + tree).with(user(me)).with(csrf())).getStatus()).isEqualTo(204);
        assertThat(kept).doesNotExist();
    }

    @Test
    void theSameContentIsStoredOnceButEveryoneHasToSendIt() throws Exception {
        assertThat(upload(key, PHOTO, bytes(500, 3)).getStatus()).isEqualTo(204);
        AccountPrincipal other = account();
        String otherKey = keyFor(other);
        sync(otherKey, project, PHOTO);
        // ein fremdes Konto hat die Datei nicht, nur weil jemand anderes sie gesendet hat
        assertThat(listing(otherKey)).containsEntry(PHOTO, "-1 0");

        assertThat(upload(otherKey, PHOTO, bytes(500, 3)).getStatus()).isEqualTo(204);

        assertThat(jdbc.sql("SELECT count(*) FROM fh_files").query(Long.class).single()).isEqualTo(2);
        assertThat(blobCount()).isEqualTo(1);
    }

    @Test
    void theLimitsRefuseWithAMessage() throws Exception {
        var tooBig = upload(key, PHOTO, bytes(1025, 4));
        assertThat(tooBig.getStatus()).isEqualTo(422);
        assertThat(tooBig.getHeader("X-Vornfahren-Message")).contains("Datei");
        assertThat(upload(key, "Media\\fremd.jpg", bytes(10, 4)).getStatus()).as("nicht verknüpft").isEqualTo(422);
        assertThat(upload(key, PROGRAM, bytes(10, 4)).getStatus()).as("Dateityp").isEqualTo(422);

        assertThat(upload(key, PHOTO, bytes(1024, 5)).getStatus()).isEqualTo(204);
        assertThat(upload(key, LETTER, bytes(1024, 6)).getStatus()).isEqualTo(204);
        sync(key, project, PHOTO, LETTER, "Media\\drittes.png");
        var full = upload(key, "Media\\drittes.png", bytes(10, 7));
        assertThat(full.getStatus()).isEqualTo(422);
        assertThat(URLDecoder.decode(full.getHeader("X-Vornfahren-Message"), StandardCharsets.UTF_8)).contains("aufgebraucht");
        assertThat(listing(key)).containsEntry("frei", "0 1024");
        assertThat(blobCount()).isEqualTo(2);
    }

    @Test
    void aReplacedOrNoLongerLinkedFileGoesAfterAWhile() throws Exception {
        byte[] first = bytes(100, 8);
        byte[] second = bytes(101, 9);
        upload(key, PHOTO, first);
        upload(key, PHOTO, second);
        upload(key, LETTER, bytes(50, 10));
        listing(key);
        assertThat(blob(first)).doesNotExist();
        assertThat(blob(second)).exists();

        sync(key, project, LETTER);
        listing(key);
        assertThat(blob(second)).as("noch aufgehoben").exists();
        sync(key, project, LETTER, PHOTO);
        assertThat(listing(key)).containsEntry(PHOTO, "101 1700000000");

        sync(key, project, LETTER);
        jdbc.sql("UPDATE fh_files SET missing_since = now() - interval '31 days' WHERE missing_since IS NOT NULL").update();
        listing(key);
        assertThat(blob(second)).doesNotExist();
        assertThat(blob(bytes(50, 10))).exists();
    }

    @Test
    void deletingTheTreeDeletesItsFilesAndALostStoreCountsAsMissing() throws Exception {
        byte[] photo = bytes(200, 11);
        upload(key, PHOTO, photo);
        Files.delete(blob(photo));
        assertThat(listing(key)).containsEntry(PHOTO, "-1 0");

        upload(key, PHOTO, photo);
        UUID tree = jdbc.sql("SELECT tree_id FROM tree_owners WHERE account_id = :account").param("account", me.id())
                .query((rs, i) -> rs.getObject("tree_id", UUID.class)).single();
        assertThat(perform(delete("/api/trees/" + tree).with(user(me)).with(csrf())).getStatus()).isEqualTo(204);

        assertThat(blob(photo)).doesNotExist();
    }

    @Test
    void onlyThePluginKeyMaySendAndOnlyForAKnownProject() throws Exception {
        assertThat(perform(put("/api/fh/files").queryParam("project", project).queryParam("file", PHOTO)
                .queryParam("modified", "1").content(bytes(1, 1)).with(user(me)).with(csrf())).getStatus())
                .as("Sitzung genügt nicht").isEqualTo(403);
        assertThat(upload("falsch", PHOTO, bytes(1, 1)).getStatus()).isIn(401, 403);
        // ein anderes Konto kennt dieses Projekt nicht
        assertThat(upload(keyFor(account()), PHOTO, bytes(1, 1)).getStatus()).isEqualTo(422);
        var unknown = perform(withKey(get("/api/fh/files").queryParam("project", "C:\\x\\Neu.fh_data\\Neu.ged"), key));
        assertThat(JsonPath.<String>read(unknown.getContentAsString(), "$.detail")).contains("noch nicht synchronisiert");
    }
}
