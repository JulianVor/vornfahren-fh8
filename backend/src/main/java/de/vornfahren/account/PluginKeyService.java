package de.vornfahren.account;

import de.vornfahren.common.web.ForbiddenException;
import de.vornfahren.common.web.NotFoundException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Verbindet das Family-Historian-Plugin mit einem Konto, ohne dass dort ein Passwort eingegeben wird: Das Plugin meldet
 * eine Anfrage an und oeffnet den Browser; der angemeldete Besitzer erlaubt sie nach Vergleich eines Codes; danach holt
 * das Plugin einmal seinen Schluessel ab. Mit ihm kann es nur Projektdaten senden. Offene Anfragen gelten kurz und
 * stehen nur im Speicher; von den Schluesseln wird nur die Pruefsumme gespeichert.
 */
@Service
public class PluginKeyService {

    static final Duration VALID = Duration.ofMinutes(10);
    private static final int MAX_PENDING = 50;
    /** ohne 0/O, 1/I/L: der Code wird von Hand verglichen */
    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    /** @param device Geheimnis des Plugins zum Abholen; @param code zum Vergleichen im Browser */
    public record Started(String device, String code, long minutes) {
    }

    /** @param allowed ob das angemeldete Konto verbinden darf */
    public record Request(String code, String name, boolean approved, boolean allowed) {
    }

    public record Key(UUID id, String name, Instant createdAt, Instant lastUsedAt) {
    }

    private static final class Pending {
        private final String deviceHash;
        private final String name;
        private final Instant expires;
        private UUID account;

        private Pending(String deviceHash, String name, Instant expires) {
            this.deviceHash = deviceHash;
            this.name = name;
            this.expires = expires;
        }
    }

    private final JdbcClient jdbc;
    private final Access access;
    private final SecureRandom random = new SecureRandom();
    /** Code -> Anfrage, aelteste zuerst */
    private final Map<String, Pending> pending = new LinkedHashMap<>();

    public PluginKeyService(JdbcClient jdbc, Access access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    public synchronized Started start(String name) {
        forgetExpired();
        // Ohne Anmeldung erreichbar: die Zahl offener Anfragen bleibt begrenzt, die aelteste weicht
        while (pending.size() >= MAX_PENDING) {
            pending.remove(pending.keySet().iterator().next());
        }
        String code;
        do {
            code = code();
        } while (pending.containsKey(code));
        String device = secret();
        String label = name == null ? "" : name.replaceAll("\\p{Cntrl}", "").strip();
        label = label.isEmpty() ? "Family Historian" : label.substring(0, Math.min(label.length(), 80));
        pending.put(code, new Pending(hash(device), label, Instant.now().plus(VALID)));
        return new Started(device, code, VALID.toMinutes());
    }

    public synchronized Request request(String code, UUID account) {
        Pending found = find(code);
        return new Request(normalize(code), found.name, found.account != null, mayConnect(account));
    }

    public synchronized void approve(String code, UUID account) {
        if (!mayConnect(account)) {
            throw new ForbiddenException("Family Historian verbinden darf nur, wem ein Stammbaum gehört.");
        }
        Pending found = find(code);
        if (found.account != null && !found.account.equals(account)) {
            throw new ForbiddenException("Diese Anfrage wurde schon erlaubt.");
        }
        found.account = account;
    }

    /**
     * Das Plugin holt seinen Schluessel ab, genau einmal.
     *
     * @return leer, solange noch niemand erlaubt hat
     * @throws NotFoundException wenn die Anfrage unbekannt, abgelaufen oder schon eingeloest ist
     */
    public synchronized Optional<String> collect(String device) {
        forgetExpired();
        String deviceHash = hash(device == null ? "" : device);
        var entry = pending.entrySet().stream().filter(e -> e.getValue().deviceHash.equals(deviceHash)).findFirst()
                .orElseThrow(() -> new NotFoundException("Die Anfrage ist abgelaufen."));
        Pending found = entry.getValue();
        if (found.account == null) {
            return Optional.empty();
        }
        String key = secret();
        jdbc.sql("INSERT INTO plugin_keys (id, account_id, name, token_hash) VALUES (:id, :account, :name, :hash)")
                .param("id", UUID.randomUUID()).param("account", found.account).param("name", found.name)
                .param("hash", hash(key)).update();
        pending.remove(entry.getKey());
        return Optional.of(key);
    }

    /** Das Konto zum Schluessel; merkt sich, wann er zuletzt benutzt wurde. */
    Optional<AccountPrincipal> authenticate(String key) {
        return jdbc.sql("UPDATE plugin_keys k SET last_used_at = now() FROM accounts a WHERE k.token_hash = :hash "
                        + "AND a.id = k.account_id RETURNING a.id, a.email, a.display_name")
                .param("hash", hash(key))
                .query((rs, i) -> new AccountPrincipal(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("display_name"), ""))
                .optional();
    }

    public List<Key> keys(UUID account) {
        return jdbc.sql("SELECT * FROM plugin_keys WHERE account_id = :account ORDER BY created_at, id").param("account", account)
                .query((rs, i) -> new Key(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("last_used_at") == null ? null : rs.getTimestamp("last_used_at").toInstant()))
                .list();
    }

    public void remove(UUID id, UUID account) {
        if (jdbc.sql("DELETE FROM plugin_keys WHERE id = :id AND account_id = :account").param("id", id)
                .param("account", account).update() == 0) {
            throw new NotFoundException("Eintrag", id);
        }
    }

    /** Wem ein Stammbaum gehoert; und das erste Konto, solange es noch keinen gibt. */
    private boolean mayConnect(UUID account) {
        return access.memberships(account).containsValue(Role.OWNER)
                || access.firstAccount().filter(account::equals).isPresent();
    }

    private Pending find(String code) {
        forgetExpired();
        Pending found = pending.get(normalize(code));
        if (found == null) {
            throw new NotFoundException("Diese Anfrage gibt es nicht oder sie ist abgelaufen.");
        }
        return found;
    }

    private void forgetExpired() {
        Instant now = Instant.now();
        pending.values().removeIf(p -> p.expires.isBefore(now));
    }

    private static String normalize(String code) {
        return code == null ? "" : code.strip().toUpperCase();
    }

    private String code() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i == 4) {
                code.append('-');
            }
            code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    private String secret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
