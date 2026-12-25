package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.UserDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@AdminOnly
@Tag(name = "Nutzer", description = "Die Konten auf diesem Server")
public class UserController {

    private final UserService users;
    private final Access access;

    public UserController(UserService users, Access access) {
        this.users = users;
        this.access = access;
    }

    @GetMapping
    public List<UserDto> users() {
        return users.users(access.currentAccountId());
    }

    @DeleteMapping("/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Konto samt seinen Stammbäumen löschen")
    public void remove(@PathVariable UUID accountId) {
        users.remove(accountId, access.currentAccountId());
    }
}
