package de.vornfahren.account;

import de.vornfahren.account.AccountDtos.InviteInput;
import de.vornfahren.account.AccountDtos.MemberDto;
import de.vornfahren.account.AccountDtos.NewInvitation;
import de.vornfahren.account.AccountDtos.OpenInvitation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trees/{treeId}")
@OwnerOnly
@Tag(name = "Zugang", description = "Familienmitglieder und Einladungen")
public class MemberController {

    private final MemberService members;
    private final Access access;

    public MemberController(MemberService members, Access access) {
        this.members = members;
        this.access = access;
    }

    @GetMapping("/members")
    public List<MemberDto> members(@PathVariable UUID treeId) {
        return members.members(treeId, access.currentAccountId());
    }

    @DeleteMapping("/members/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Einem Familienmitglied den Zugang entziehen")
    public void remove(@PathVariable UUID treeId, @Unscoped @PathVariable UUID accountId) {
        members.remove(treeId, accountId);
    }

    @GetMapping("/invitations")
    public List<OpenInvitation> invitations(@PathVariable UUID treeId) {
        return members.open(treeId);
    }

    @PostMapping("/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Einladungslink erzeugen (einmal verwendbar, 14 Tage gültig)")
    public NewInvitation invite(@PathVariable UUID treeId, @Valid @RequestBody InviteInput in) {
        return members.invite(treeId, in.name(), access.currentAccountId());
    }

    @DeleteMapping("/invitations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Offene Einladung zurückziehen")
    public void revoke(@PathVariable UUID treeId, @PathVariable UUID id) {
        members.revoke(treeId, id);
    }
}
