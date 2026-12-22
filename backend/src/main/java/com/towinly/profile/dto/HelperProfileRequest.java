package com.towinly.profile.dto;

import com.towinly.common.enums.Gender;
import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class HelperProfileRequest {

    @NotBlank
    @Size(max = 100)
    private String name;

    @NotNull @Min(18) @Max(80)
    private Integer age;

    @Size(max = 1000)
    private String bio;
    @Size(max = 50, message = "Please choose fewer.")
    private String[] skillsOffered;
    @Size(max = 50, message = "Please choose fewer.")
    private String[] languages;
    @Size(max = 50, message = "Please choose fewer.")
    private String[] availabilityDays;
    @Size(max = 50, message = "Please choose fewer.")
    private String[] availabilityTimes;
    @Size(max = 50, message = "Please choose fewer.")
    private String[] hobbies;
    @Size(max = 255)
    private String occupation;
    private Gender gender;
    @Pattern(regexp = "^(https://.*)?$", message = "Must be a valid HTTPS URL or empty")
    @Size(max = 500)
    private String facebookUrl;
    @Pattern(regexp = "^(https://.*)?$", message = "Must be a valid HTTPS URL or empty")
    @Size(max = 500)
    private String instagramUrl;
    @Past(message = "Please check the date of birth.")
    private java.time.LocalDate dateOfBirth;

    @AssertTrue(message = "Please check the date of birth.")
    public boolean isDateOfBirthPossible() {
        return dateOfBirth == null || dateOfBirth.getYear() >= 1900;
    }
}
