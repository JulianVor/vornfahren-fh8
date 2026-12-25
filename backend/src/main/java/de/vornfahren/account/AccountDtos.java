package de.vornfahren.account;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class AccountDtos {
    private AccountDtos() {
    }

    /** @param admin darf die Nutzer sehen und löschen */
    public record AccountDto(String email, String name, boolean admin) {
    }

    /** @param local Anfrage vom selben Rechner; sonst braucht es zum Einrichten und Registrieren den Einrichtungscode */
    public record Status(boolean setupRequired, boolean recovery, boolean local, AccountDto account) {
    }

    /** Für die Ersteinrichtung und das Registrieren. */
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

    public record UserDto(UUID accountId, String name, String email, Instant since, int trees, boolean self) {
    }
}
