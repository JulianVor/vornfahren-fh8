package de.vornfahren.account;

import de.vornfahren.common.web.ForbiddenException;
import de.vornfahren.common.web.TooManyAttemptsException;
import de.vornfahren.common.web.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Service;

/** Passwort und Einrichtungscode prüfen, Sitzung beginnen, Raten bremsen. */
@Service
public class LoginService {

    private static final int MAX_FAILURES = 5;
    private static final Duration WINDOW = Duration.ofMinutes(15);

    private final AccountService accounts;
    private final PasswordEncoder encoder;
    private final RememberMeServices rememberMe;
    private final HttpSessionSecurityContextRepository sessions = new HttpSessionSecurityContextRepository();
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    /** Damit eine unbekannte Adresse gleich lange dauert wie ein falsches Passwort */
    private final String dummyHash;

    public LoginService(AccountService accounts, PasswordEncoder encoder, RememberMeServices rememberMe) {
        this.accounts = accounts;
        this.encoder = encoder;
        this.rememberMe = rememberMe;
        this.dummyHash = encoder.encode("kein-konto");
    }

    /** Passwortprüfung mit Bremse, ohne anzumelden. */
    public AccountPrincipal verify(String email, String password, HttpServletRequest request) {
        Deque<Instant> recent = attempts(email.strip().toLowerCase() + "|" + request.getRemoteAddr());
        synchronized (recent) {
            requireNotBlocked(recent);
            AccountPrincipal account = accounts.findByEmail(email).orElse(null);
            boolean matches = encoder.matches(password, account == null ? dummyHash : account.passwordHash());
            if (account == null || !matches) {
                recent.addLast(Instant.now());
                throw new UnauthorizedException("E-Mail-Adresse oder Passwort ist falsch.");
            }
            recent.clear();
            return account;
        }
    }

    /** Zum Einrichten und Registrieren von einem anderen Rechner aus; am Rechner selbst braucht es keinen Code. */
    public void verifyCode(String code, boolean local, HttpServletRequest request) {
        if (local) {
            return;
        }
        Deque<Instant> recent = attempts("code|" + request.getRemoteAddr());
        synchronized (recent) {
            requireNotBlocked(recent);
            if (!accounts.isSetupCode(code)) {
                recent.addLast(Instant.now());
                throw new ForbiddenException("Der Einrichtungscode stimmt nicht.");
            }
        }
    }

    private Deque<Instant> attempts(String key) {
        if (failures.size() > 10_000) {
            // Jemand probiert massenhaft durch; der Speicher darf davon nicht volllaufen
            failures.clear();
        }
        return failures.computeIfAbsent(key, k -> new ArrayDeque<>());
    }

    private static void requireNotBlocked(Deque<Instant> recent) {
        Instant limit = Instant.now().minus(WINDOW);
        while (!recent.isEmpty() && recent.peekFirst().isBefore(limit)) {
            recent.removeFirst();
        }
        if (recent.size() >= MAX_FAILURES) {
            throw new TooManyAttemptsException("Zu viele Fehlversuche. Bitte in einer Viertelstunde erneut versuchen.");
        }
    }

    public void signIn(AccountPrincipal account, HttpServletRequest request, HttpServletResponse response) {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(account, null, account.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        sessions.saveContext(context, request, response);
        rememberMe.loginSuccess(request, response, authentication);
    }
}
