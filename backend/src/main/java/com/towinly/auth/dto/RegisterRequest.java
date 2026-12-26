package com.towinly.auth.dto;

import com.towinly.common.enums.UserRole;
import jakarta.validation.constraints.*;
import lombok.Data;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Data
public class RegisterRequest {
    @NotBlank @Pattern(regexp = "^[a-z0-9_]{3,20}$", message = "Username must be 3-20 characters: lowercase letters, numbers, underscores only")
    @Pattern(regexp = "^(?![0-9_]{3,20}$)[\\s\\S]*$", message = "Your username needs at least one letter.")
    private String username;

    @NotBlank @Size(min = 8, message = "Password must be at least 8 characters")
    private String password;

    @NotBlank @Email(message = "Enter a valid email address")
    private String email;

    @NotNull
    private UserRole role;

    @Past(message = "Date of birth must be in the past")
    private LocalDate dateOfBirth;

    /** Counted from the time zone where the day starts first, so nobody is refused on their birthday. */
    @AssertTrue(message = "Towinly is for people aged 18 and over.")
    public boolean isOldEnough() {
        return dateOfBirth == null || !dateOfBirth.isAfter(LocalDate.now(ZoneOffset.ofHours(14)).minusYears(18));
    }
}
