package de.vornfahren.account;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class AccountDtos {
    private AccountDtos() {
    }

    public record AccountDto(String email, String name) {
    }

    /** @param local Anfrage vom selben Rechner; sonst braucht die Ersteinrichtung den Einrichtungscode */
    public record Status(boolean setupRequired, boolean recovery, boolean local, AccountDto account) {
    }

    public record SetupInput(@NotBlank(message = "Bitte eine E-Mail-Adresse angeben") @Email(message = "Bitte eine gültige E-Mail-Adresse angeben")
                             @Size(max = 254) String email,
                             @Size(max = 100) String name,
                             @NotBlank(message = "Bitte ein Passwort angeben") String password,
                             String code) {
    }

    public record LoginInput(@NotBlank(message = "Bitte die E-Mail-Adresse angeben") String email,
                             @NotBlank(message = "Bitte das Passwort angeben") String password) {
    }

    public record PasswordInput(@NotBlank(message = "Bitte das bisherige Passwort angeben") String current,
                                @NotBlank(message = "Bitte ein neues Passwort angeben") String password) {
    }

    public record TokenInput(@NotBlank String token) {
    }

    /** E-Mail und Name sind nur nötig, wenn noch niemand angemeldet ist. */
    public record AcceptInput(@NotBlank String token, @Email(message = "Bitte eine gültige E-Mail-Adresse angeben") @Size(max = 254) String email,
                              @Size(max = 100) String name, String password) {
    }

    public record InvitationInfo(String treeName, String name, String invitedBy) {
    }

    public record InviteInput(@NotBlank(message = "Bitte angeben, für wen die Einladung ist") @Size(max = 100) String name) {
    }

    /** Der Schlüssel steht nur hier, gespeichert wird bloß sein Fingerabdruck. */
    public record NewInvitation(UUID id, String name, String token, Instant expiresAt) {
    }

    public record OpenInvitation(UUID id, String name, Instant createdAt, Instant expiresAt) {
    }

    public record MemberDto(UUID accountId, String name, String email, Role role, Instant since, boolean self) {
    }
}
