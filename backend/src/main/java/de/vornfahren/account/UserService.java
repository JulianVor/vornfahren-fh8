package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.UserDto;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.NotFoundException;
import de.vornfahren.tree.TreeService;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Die Konten auf diesem Server, verwaltet vom Konto aus der Ersteinrichtung. */
@Service
public class UserService {

    private final JdbcClient jdbc;
    private final TreeService trees;
    private final TransactionTemplate tx;

    public UserService(JdbcClient jdbc, TreeService trees, PlatformTransactionManager tm) {
        this.jdbc = jdbc;
        this.trees = trees;
        this.tx = new TransactionTemplate(tm);
    }

    public List<UserDto> users(UUID self) {
        return jdbc.sql("SELECT a.id, a.display_name, a.email, a.created_at, "
                        + "(SELECT count(*) FROM tree_owners o WHERE o.account_id = a.id) AS trees "
                        + "FROM accounts a ORDER BY a.created_at, a.id")
                .query((rs, i) -> new UserDto(rs.getObject("id", UUID.class), rs.getString("display_name"), rs.getString("email"),
                        rs.getTimestamp("created_at").toInstant(), rs.getInt("trees"), rs.getObject("id", UUID.class).equals(self)))
                .list();
    }

    /** Löscht das Konto samt seinen Stammbäumen. */
    public void remove(UUID accountId, UUID self) {
        if (accountId.equals(self)) {
            throw new BusinessRuleException("Das eigene Konto lässt sich hier nicht löschen.");
        }
        tx.executeWithoutResult(s -> {
            if (jdbc.sql("SELECT count(*) FROM accounts WHERE id = :id").param("id", accountId).query(Long.class).single() == 0) {
                throw new NotFoundException("Konto", accountId);
            }
            jdbc.sql("SELECT tree_id FROM tree_owners WHERE account_id = :account").param("account", accountId)
                    .query((rs, i) -> rs.getObject("tree_id", UUID.class)).list().forEach(trees::delete);
            jdbc.sql("DELETE FROM accounts WHERE id = :id").param("id", accountId).update();
        });
    }
}
