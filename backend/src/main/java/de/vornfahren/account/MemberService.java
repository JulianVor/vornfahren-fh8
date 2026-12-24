package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.AcceptInput;
import de.vornfahren.account.AccountDtos.InvitationInfo;
import de.vornfahren.account.AccountDtos.MemberDto;
import de.vornfahren.account.AccountDtos.NewInvitation;
import de.vornfahren.account.AccountDtos.OpenInvitation;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Wer hat Zugang zu einem Stammbaum, und wie kommt jemand hinzu. */
@Service
public class MemberService {

    static final Duration INVITATION_VALIDITY = Duration.ofDays(14);
    private static final String INVALID = "Diese Einladung ist nicht mehr gültig. Bitte lassen Sie sich eine neue schicken.";
    private static final String OPEN = "i.used_at IS NULL AND i.expires_at > now()";

    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final LoginService login;
    private final TransactionTemplate tx;
    private final SecureRandom random = new SecureRandom();

    public MemberService(JdbcClient jdbc, AccountService accounts, LoginService login, PlatformTransactionManager tm) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.login = login;
        this.tx = new TransactionTemplate(tm);
    }

    public List<MemberDto> members(UUID treeId, UUID self) {
        return jdbc.sql("SELECT a.id, a.display_name, a.email, m.role, m.created_at FROM tree_members m "
                        + "JOIN accounts a ON a.id = m.account_id WHERE m.tree_id = :tree ORDER BY m.role DESC, a.display_name")
                .param("tree", treeId)
                .query((rs, i) -> new MemberDto(rs.getObject("id", UUID.class), rs.getString("display_name"), rs.getString("email"),
                        Role.valueOf(rs.getString("role")), rs.getTimestamp("created_at").toInstant(),
                        rs.getObject("id", UUID.class).equals(self)))
                .list();
    }

    /** Entzieht den Zugang; ein Konto ohne jeden Stammbaum wird mit entfernt. */
    public void remove(UUID treeId, UUID accountId) {
        tx.executeWithoutResult(s -> {
            int removed = jdbc.sql("DELETE FROM tree_members WHERE tree_id = :tree AND account_id = :account AND role = 'MEMBER'")
                    .param("tree", treeId).param("account", accountId).update();
            if (removed == 0) {
                throw new NotFoundException("Familienmitglied", accountId);
            }
            jdbc.sql("DELETE FROM accounts a WHERE a.id = :account "
                            + "AND NOT EXISTS (SELECT 1 FROM tree_members m WHERE m.account_id = a.id)")
                    .param("account", accountId).update();
        });
    }

    public NewInvitation invite(UUID treeId, String name, UUID by) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expires = Instant.now().plus(INVITATION_VALIDITY);
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO invitations (id, tree_id, name, token_hash, created_by, expires_at) "
                        + "VALUES (:id, :tree, :name, :hash, :by, :expires)")
                .param("id", id).param("tree", treeId).param("name", name.strip()).param("hash", hash(token))
                .param("by", by).param("expires", Timestamp.from(expires)).update();
        return new NewInvitation(id, name.strip(), token, expires);
    }

    public List<OpenInvitation> open(UUID treeId) {
        return jdbc.sql("SELECT i.* FROM invitations i WHERE i.tree_id = :tree AND " + OPEN + " ORDER BY i.created_at DESC")
                .param("tree", treeId)
                .query((rs, i) -> new OpenInvitation(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("expires_at").toInstant()))
                .list();
    }

    public void revoke(UUID treeId, UUID invitationId) {
        jdbc.sql("DELETE FROM invitations WHERE id = :id AND tree_id = :tree")
                .param("id", invitationId).param("tree", treeId).update();
    }

    public InvitationInfo describe(String token) {
        return jdbc.sql("SELECT t.name AS tree_name, i.name, a.display_name AS invited_by FROM invitations i "
                        + "JOIN trees t ON t.id = i.tree_id JOIN accounts a ON a.id = i.created_by WHERE i.token_hash = :hash AND " + OPEN)
                .param("hash", hash(token))
                .query((rs, i) -> new InvitationInfo(rs.getString("tree_name"), rs.getString("name"), rs.getString("invited_by")))
                .optional().orElseThrow(() -> new BusinessRuleException(INVALID));
    }

    /**
     * @param signedIn angemeldetes Konto oder null; dann entsteht ein neues Konto, oder ein vorhandenes weist sich mit seinem
     *                 Passwort aus
     */
    public AccountPrincipal accept(AcceptInput in, AccountPrincipal signedIn, HttpServletRequest request) {
        describe(in.token());
        AccountPrincipal existing = signedIn;
        if (existing == null) {
            if (blank(in.email()) || blank(in.password())) {
                throw new BusinessRuleException("Bitte E-Mail-Adresse und Passwort angeben.");
            }
            if (accounts.findByEmail(in.email()).isPresent()) {
                existing = login.verify(in.email(), in.password(), request);
            } else if (blank(in.name())) {
                throw new BusinessRuleException("Bitte Ihren Namen angeben.");
            }
        }
        AccountPrincipal known = existing;
        return tx.execute(s -> {
            AccountPrincipal account = known != null ? known : accounts.create(in.email(), in.name(), in.password());
            UUID tree = jdbc.sql("UPDATE invitations SET used_at = now(), used_by = :account WHERE token_hash = :hash "
                            + "AND used_at IS NULL AND expires_at > now() RETURNING tree_id")
                    .param("account", account.id()).param("hash", hash(in.token()))
                    .query((rs, i) -> rs.getObject("tree_id", UUID.class))
                    .optional().orElseThrow(() -> new BusinessRuleException(INVALID));
            jdbc.sql("INSERT INTO tree_members (tree_id, account_id, role) VALUES (:tree, :account, 'MEMBER') ON CONFLICT DO NOTHING")
                    .param("tree", tree).param("account", account.id()).update();
            return account;
        });
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.strip().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
