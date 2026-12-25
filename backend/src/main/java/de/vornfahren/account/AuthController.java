package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.AccountDto;
import de.vornfahren.account.AccountDtos.LoginInput;
import de.vornfahren.account.AccountDtos.PasswordInput;
import de.vornfahren.account.AccountDtos.SetupInput;
import de.vornfahren.account.AccountDtos.Status;
import de.vornfahren.common.web.UnauthorizedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Anmelden, Registrieren und Ersteinrichtung. Abmelden übernimmt Spring Security (POST /api/auth/logout). */
@RestController
@RequestMapping("/api/auth")
@SelfScoped
@Tag(name = "Anmeldung")
public class AuthController {

    private final AccountService accounts;
    private final LoginService login;
    private final LocalAccess local;
    private final Access access;

    public AuthController(AccountService accounts, LoginService login, LocalAccess local, Access access) {
        this.accounts = accounts;
        this.login = login;
        this.local = local;
        this.access = access;
    }

    @GetMapping("/status")
    @Operation(summary = "Ist jemand angemeldet, muss noch eingerichtet werden?")
    public Status status(HttpServletRequest request) {
        return new Status(accounts.setupRequired(), accounts.recovery(), local.isLocal(request),
                access.current().map(this::dto).orElse(null));
    }

    @PostMapping("/setup")
    @Operation(summary = "Erstes Konto anlegen (oder mit RECOVERY=true ein Passwort neu vergeben)")
    public AccountDto setup(@Valid @RequestBody SetupInput in, HttpServletRequest request, HttpServletResponse response) {
        login.verifyCode(in.code(), local.isLocal(request), request);
        AccountPrincipal account = accounts.setup(in);
        login.signIn(account, request, response);
        return dto(account);
    }

    @PostMapping("/register")
    @Operation(summary = "Selbst ein Konto anlegen; von einem anderen Rechner nur mit dem Einrichtungscode")
    public AccountDto register(@Valid @RequestBody SetupInput in, HttpServletRequest request, HttpServletResponse response) {
        login.verifyCode(in.code(), local.isLocal(request), request);
        AccountPrincipal account = accounts.register(in);
        login.signIn(account, request, response);
        return dto(account);
    }

    @PostMapping("/login")
    public AccountDto login(@Valid @RequestBody LoginInput in, HttpServletRequest request, HttpServletResponse response) {
        AccountPrincipal account = login.verify(in.email(), in.password(), request);
        login.signIn(account, request, response);
        return dto(account);
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Eigenes Passwort ändern")
    public void password(@Valid @RequestBody PasswordInput in, HttpServletRequest request, HttpServletResponse response) {
        AccountPrincipal account = access.current().orElseThrow(() -> new UnauthorizedException("Bitte anmelden."));
        accounts.changePassword(account, in.current(), in.password());
        // Die bisherige "angemeldet bleiben"-Kennung haengt am alten Passwort
        login.signIn(accounts.findByEmail(account.email()).orElseThrow(), request, response);
    }

    private AccountDto dto(AccountPrincipal p) {
        return new AccountDto(p.email(), p.name(), access.isAdmin(p.id()));
    }
}
