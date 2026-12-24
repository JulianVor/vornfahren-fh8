package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.SetupInput;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.ForbiddenException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Konten und Ersteinrichtung. */
@Service
public class AccountService {

    public static final int MIN_PASSWORD = 10;

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final TransactionTemplate tx;
    private final String setupCode;
    private final boolean recovery;

    public AccountService(JdbcClient jdbc, PasswordEncoder encoder, PlatformTransactionManager tm,
                          @Value("${vornfahren.auth.setup-code:}") String setupCode,
                          @Value("${vornfahren.auth.recovery:false}") boolean recovery) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.tx = new TransactionTemplate(tm);
        this.setupCode = setupCode.strip();
        this.recovery = recovery;
    }

    public boolean setupRequired() {
        return jdbc.sql("SELECT count(*) FROM accounts").query(Long.class).single() == 0;
    }

    public boolean recovery() {
        return recovery;
    }

    public Optional<AccountPrincipal> findByEmail(String email) {
        return jdbc.sql("SELECT * FROM accounts WHERE lower(email) = lower(:email)")
                .param("email", email == null ? "" : email.strip())
                .query((rs, i) -> new AccountPrincipal(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("display_name"), rs.getString("password_hash")))
                .optional();
    }

    public AccountPrincipal create(String email, String name, String password) {
        checkPassword(password);
        jdbc.sql("INSERT INTO accounts (email, display_name, password_hash) VALUES (:email, :name, :hash)")
                .param("email", email.strip()).param("name", name.strip()).param("hash", encoder.encode(password)).update();
        return findByEmail(email).orElseThrow();
    }

    /**
     * Legt das erste Konto an und gibt ihm alle Stämme, die noch niemandem gehören. Ist {@code vornfahren.auth.recovery}
     * gesetzt, wird stattdessen das Passwort eines vorhandenen Kontos neu vergeben.
     *
     * @param local Anfrage vom selben Rechner; sonst muss der Einrichtungscode stimmen
     */
    public synchronized AccountPrincipal setup(SetupInput in, boolean local) {
        boolean first = setupRequired();
        if (!first && !recovery) {
            throw new ForbiddenException("Die Einrichtung ist bereits abgeschlossen.");
        }
        if (!local && (setupCode.isEmpty() || !setupCode.equals(in.code() == null ? "" : in.code().strip()))) {
            throw new ForbiddenException("Die Einrichtung geht nur am Rechner selbst oder mit dem Einrichtungscode.");
        }
        if (first && (in.name() == null || in.name().isBlank())) {
            throw new BusinessRuleException("Bitte Ihren Namen angeben.");
        }
        return tx.execute(s -> {
            if (first) {
                AccountPrincipal account = create(in.email(), in.name(), in.password());
                jdbc.sql("INSERT INTO tree_members (tree_id, account_id, role) SELECT t.id, :account, 'OWNER' FROM trees t "
                                + "WHERE NOT EXISTS (SELECT 1 FROM tree_members m WHERE m.tree_id = t.id)")
                        .param("account", account.id()).update();
                return account;
            }
            AccountPrincipal known = findByEmail(in.email())
                    .orElseThrow(() -> new BusinessRuleException("Zu dieser E-Mail-Adresse gibt es kein Konto."));
            setPassword(known.id(), in.password());
            return findByEmail(in.email()).orElseThrow();
        });
    }

    public void changePassword(AccountPrincipal account, String current, String password) {
        AccountPrincipal stored = findByEmail(account.email()).orElseThrow();
        if (!encoder.matches(current, stored.passwordHash())) {
            throw new BusinessRuleException("Das bisherige Passwort stimmt nicht.");
        }
        setPassword(account.id(), password);
    }

    private void setPassword(UUID account, String password) {
        checkPassword(password);
        jdbc.sql("UPDATE accounts SET password_hash = :hash WHERE id = :id")
                .param("hash", encoder.encode(password)).param("id", account).update();
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new BusinessRuleException("Das Passwort braucht mindestens " + MIN_PASSWORD + " Zeichen.");
        }
        // BCrypt wertet nicht mehr als 72 Bytes aus
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessRuleException("Das Passwort ist zu lang (höchstens 72 Zeichen, Umlaute zählen doppelt).");
        }
    }
}
