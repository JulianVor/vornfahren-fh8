package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.SetupInput;
import de.vornfahren.common.web.BusinessRuleException;
import de.vornfahren.common.web.ForbiddenException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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

    /** Stimmt der Einrichtungscode? Ohne festgelegten Code passt keiner. */
    boolean isSetupCode(String code) {
        return !setupCode.isEmpty() && code != null && MessageDigest.isEqual(
                setupCode.getBytes(StandardCharsets.UTF_8), code.strip().getBytes(StandardCharsets.UTF_8));
    }

    /** Ein weiteres Konto mit eigenen Stammbäumen. Den Einrichtungscode hat der Aufrufer schon geprüft. */
    public synchronized AccountPrincipal register(SetupInput in) {
        if (setupRequired()) {
            throw new ForbiddenException("Die Anwendung ist noch nicht eingerichtet.");
        }
        requireName(in);
        if (findByEmail(in.email()).isPresent()) {
            throw new BusinessRuleException("Zu dieser E-Mail-Adresse gibt es schon ein Konto. Bitte melden Sie sich damit an.");
        }
        return create(in.email(), in.name(), in.password());
    }

    /**
     * Legt das erste Konto an und gibt ihm alle Stämme, die noch niemandem gehören. Ist {@code vornfahren.auth.recovery}
     * gesetzt, wird stattdessen das Passwort eines vorhandenen Kontos neu vergeben. Den Einrichtungscode hat der Aufrufer
     * schon geprüft.
     */
    public synchronized AccountPrincipal setup(SetupInput in) {
        boolean first = setupRequired();
        if (!first && !recovery) {
            throw new ForbiddenException("Die Einrichtung ist bereits abgeschlossen.");
        }
        if (first) {
            requireName(in);
        }
        return tx.execute(s -> {
            if (first) {
                AccountPrincipal account = create(in.email(), in.name(), in.password());
                jdbc.sql("INSERT INTO tree_owners (tree_id, account_id) SELECT t.id, :account FROM trees t "
                                + "WHERE NOT EXISTS (SELECT 1 FROM tree_owners o WHERE o.tree_id = t.id)")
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

    private static void requireName(SetupInput in) {
        if (in.name() == null || in.name().isBlank()) {
            throw new BusinessRuleException("Bitte Ihren Namen angeben.");
        }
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
