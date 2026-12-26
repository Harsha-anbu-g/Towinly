package com.towinly.profile.dto;

import lombok.Builder;
import lombok.Data;
import java.util.UUID;

@Data
@Builder
public class ProfileResponse {
    private UUID userId;
    private String username;
    private String email;
    private String authProvider;
    // Whether the account can sign in with a password (false = Google-only so far)
    private boolean hasPassword;
    private String name;
    private Integer age;
    private String photoUrl;
    private String bio;
    private String[] interests;
    private String[] languages;
    private String role;
    private Integer trustScore;
    private String trustTier;
    // Other people read VERIFIED or NONE here; only the owner reads the other states
    private String verificationStatus;
    private boolean idVerified;
    private String city;
    private boolean townHidden;
    private String lookingFor;
    private String[] skillsOffered;
    private String[] availabilityDays;
    private String[] availabilityTimes;
    private String backgroundCheckStatus;
    private boolean phoneVerified;
    private String phone;
    private String[] hobbies;
    private String occupation;
    private String gender;
    private String facebookUrl;
    private String instagramUrl;
    private String dateOfBirth;
}
