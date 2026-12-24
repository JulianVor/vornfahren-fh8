package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.AcceptInput;
import de.vornfahren.account.AccountDtos.AccountDto;
import de.vornfahren.account.AccountDtos.InvitationInfo;
import de.vornfahren.account.AccountDtos.LoginInput;
import de.vornfahren.account.AccountDtos.PasswordInput;
import de.vornfahren.account.AccountDtos.SetupInput;
import de.vornfahren.account.AccountDtos.Status;
import de.vornfahren.account.AccountDtos.TokenInput;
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

/** Anmelden, Ersteinrichtung und Einladungen annehmen. Abmelden übernimmt Spring Security (POST /api/auth/logout). */
@RestController
@RequestMapping("/api/auth")
@SelfScoped
@Tag(name = "Anmeldung")
public class AuthController {

    private final AccountService accounts;
    private final LoginService login;
    private final MemberService members;
    private final LocalAccess local;
    private final Access access;

    public AuthController(AccountService accounts, LoginService login, MemberService members, LocalAccess local, Access access) {
        this.accounts = accounts;
        this.login = login;
        this.members = members;
        this.local = local;
        this.access = access;
    }

    @GetMapping("/status")
    @Operation(summary = "Ist jemand angemeldet, muss noch eingerichtet werden?")
    public Status status(HttpServletRequest request) {
        return new Status(accounts.setupRequired(), accounts.recovery(), local.isLocal(request),
                access.current().map(AuthController::dto).orElse(null));
    }

    @PostMapping("/setup")
    @Operation(summary = "Erstes Konto anlegen (oder mit RECOVERY=true ein Passwort neu vergeben)")
    public AccountDto setup(@Valid @RequestBody SetupInput in, HttpServletRequest request, HttpServletResponse response) {
        AccountPrincipal account = accounts.setup(in, local.isLocal(request));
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

    @PostMapping("/invitation")
    @Operation(summary = "Wofür ist diese Einladung? (Schlüssel im Rumpf, damit er in keinem Protokoll steht)")
    public InvitationInfo invitation(@Valid @RequestBody TokenInput in) {
        return members.describe(in.token());
    }

    @PostMapping("/invitation/accept")
    @Operation(summary = "Einladung annehmen: neues Konto, vorhandenes Konto oder als bereits Angemeldeter")
    public AccountDto accept(@Valid @RequestBody AcceptInput in, HttpServletRequest request, HttpServletResponse response) {
        AccountPrincipal signedIn = access.current().orElse(null);
        AccountPrincipal account = members.accept(in, signedIn, request);
        if (signedIn == null) {
            login.signIn(account, request, response);
        }
        return dto(account);
    }

    private static AccountDto dto(AccountPrincipal p) {
        return new AccountDto(p.email(), p.name());
    }
}
