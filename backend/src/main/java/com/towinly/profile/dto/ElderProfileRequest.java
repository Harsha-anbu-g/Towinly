package com.towinly.profile.dto;

import com.towinly.common.enums.Gender;
import com.towinly.common.enums.LookingForType;
import jakarta.validation.constraints.*;
import lombok.Data;
import java.time.LocalDate;

@Data
public class ElderProfileRequest {

    @NotBlank
    @Size(max = 100)
    private String name;

    @NotNull @Min(1) @Max(150)
    private Integer age;

    @Size(max = 1000)
    private String bio;
    @Size(max = 50, message = "Please choose fewer.")
    private String[] interests;
    @Size(max = 50, message = "Please choose fewer.")
    private String[] languages;
    private LookingForType lookingFor = LookingForType.BOTH;
    @Pattern(regexp = "^(https://.*)?$", message = "Must be a valid HTTPS URL or empty")
    @Size(max = 500)
    private String facebookUrl;
    @Pattern(regexp = "^(https://.*)?$", message = "Must be a valid HTTPS URL or empty")
    @Size(max = 500)
    private String instagramUrl;
    @Size(max = 255)
    private String occupation;
    private Gender gender;
    @Past(message = "Please check the date of birth.")
    private LocalDate dateOfBirth;

    @AssertTrue(message = "Please check the date of birth.")
    public boolean isDateOfBirthPossible() {
        return dateOfBirth == null || dateOfBirth.getYear() >= 1900;
    }
}
