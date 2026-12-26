package com.towinly.profile.service;

import com.towinly.common.entity.User;
import com.towinly.common.exception.RateLimitException;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.S3Service;
import com.towinly.common.service.TrustScoreService;
import com.towinly.profile.dto.*;
import com.towinly.profile.entity.*;
import com.towinly.profile.repository.*;
import com.towinly.common.service.Ages;
import com.towinly.common.service.CoarseLocation;
import com.towinly.common.service.PhoneNumbers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.block.service.BlockService;
import java.math.BigDecimal;
import java.util.UUID;

import com.towinly.embedding.EmbeddingIndex;
import com.towinly.embedding.EmbeddingText;
import com.towinly.geocoding.PlaceSearchUnavailableException;

@Service
@RequiredArgsConstructor
public class ProfileService {

    /** For people who help. Family members save their profile the same way and have no such limit. */
    private static final int MAX_HELPER_AGE = 80;

    private final UserRepository userRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final TrustScoreService trustScoreService;
    private final com.towinly.geocoding.GeocodingService geocodingService;
    private final S3Service s3Service;
    // SEC-06: the ladder's own rung 4 is named "Socials", so the handles are
    // gated on reaching it. A repository has no dependencies of its own, so
    // reading connections here introduces no cycle.
    private final com.towinly.connection.repository.ConnectionRepository connectionRepository;
    // A block refuses the whole profile read, in both directions (see requireNoBlock).
    private final BlockService blockService;
    // A refused change reveals the number is a member's, so changes are capped per user.
    private final com.towinly.profile.security.PhoneChangeRateLimiter phoneChangeRateLimiter;
    private final EmbeddingIndex embeddingIndex;
    private final PlatformTransactionManager transactionManager;

    @Transactional
    public ProfileResponse createOrUpdateElderProfile(UUID userId, ElderProfileRequest request) {
        oneSaveAtATime(userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        ElderProfile profile = elderProfileRepository.findByUserId(userId)
                .orElseGet(() -> ElderProfile.builder().user(user).photoUrl(takeAccountPhoto(user)).build());

        profile.setName(request.getName());
        profile.setAge(request.getAge());
        profile.setBio(request.getBio());
        profile.setInterests(request.getInterests());
        profile.setLanguages(request.getLanguages());
        if (request.getLookingFor() != null) {
            profile.setLookingFor(request.getLookingFor());
        }
        profile.setFacebookUrl(request.getFacebookUrl());
        profile.setInstagramUrl(request.getInstagramUrl());
        profile.setOccupation(request.getOccupation());
        profile.setGender(request.getGender());
        if (request.getDateOfBirth() != null) {
            user.setDateOfBirth(request.getDateOfBirth());
            userRepository.save(user);
        }
        if (user.getRole() == UserRole.BOTH) {
            helperProfileRepository.findByUserId(userId).ifPresent(other -> other.setName(request.getName()));
        }
        if (user.getRole() == UserRole.FAMILY) {
            helperProfileRepository.findByUserId(userId).ifPresent(other -> {
                profile.setPhotoUrl(onePhoto(userId, profile.getPhotoUrl(), other.getPhotoUrl()));
                helperProfileRepository.delete(other);
            });
        }

        elderProfileRepository.save(profile);
        embeddingIndex.refreshProfile(userId, EmbeddingText.forElder(profile));
        trustScoreService.recalculate(userId);
        return buildProfileResponse(user, profile, null);
    }

    @Transactional
    public ProfileResponse createOrUpdateHelperProfile(UUID userId, HelperProfileRequest request) {
        oneSaveAtATime(userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        boolean tooOld = request.getAge() > MAX_HELPER_AGE || request.getDateOfBirth() != null
                && java.time.Period.between(request.getDateOfBirth(), java.time.LocalDate.now()).getYears() > MAX_HELPER_AGE;
        if (helpsPeople(user) && tooOld) {
            throw new IllegalArgumentException("Please use " + MAX_HELPER_AGE + " or less.");
        }

        HelperProfile profile = helperProfileRepository.findByUserId(userId)
                .orElseGet(() -> HelperProfile.builder().user(user).photoUrl(takeAccountPhoto(user)).build());

        profile.setName(request.getName());
        profile.setAge(request.getAge());
        profile.setBio(request.getBio());
        profile.setSkillsOffered(request.getSkillsOffered());
        profile.setLanguages(request.getLanguages());
        if (request.getAvailabilityDays() != null) profile.setAvailabilityDays(request.getAvailabilityDays());
        if (request.getAvailabilityTimes() != null) profile.setAvailabilityTimes(request.getAvailabilityTimes());
        profile.setHobbies(request.getHobbies());
        profile.setOccupation(request.getOccupation());
        profile.setGender(request.getGender());
        profile.setFacebookUrl(request.getFacebookUrl());
        profile.setInstagramUrl(request.getInstagramUrl());
        if (request.getDateOfBirth() != null) {
            profile.setDateOfBirth(request.getDateOfBirth());
            user.setDateOfBirth(request.getDateOfBirth());
            userRepository.save(user);
        }
        if (user.getRole() == UserRole.BOTH) {
            elderProfileRepository.findByUserId(userId).ifPresent(other -> other.setName(request.getName()));
        }
        if (user.getRole() == UserRole.FAMILY) {
            elderProfileRepository.findByUserId(userId).ifPresent(other -> {
                profile.setPhotoUrl(onePhoto(userId, profile.getPhotoUrl(), other.getPhotoUrl()));
                elderProfileRepository.delete(other);
            });
        }

        helperProfileRepository.save(profile);
        embeddingIndex.refreshProfile(userId, EmbeddingText.forHelper(profile));
        trustScoreService.recalculate(userId);
        return buildProfileResponse(user, null, profile);
    }

    /** Not one transaction: the town is looked up first, so no database connection waits for the map company. */
    @org.springframework.cache.annotation.CacheEvict(cacheNames = {"discovery-elders", "discovery-helpers"}, allEntries = true)
    public void updateLocation(UUID userId, Double lat, Double lng, String cityHint) {
        // SEC-01: snap to the 0.02 degree cell before storing. The phone already
        // coarsens, but the website sends the raw browser fix and any other API
        // client could too, so the grid is enforced here where every caller meets
        // it. /discover answers a distance from a caller-chosen origin, so a
        // precise stored point is trilaterable to a doorstep; a grid vertex is
        // only ever recoverable as its own ~2.2 km cell.
        BigDecimal snappedLat = CoarseLocation.snap(lat);
        BigDecimal snappedLng = CoarseLocation.snapLng(lng);
        boolean hasPoint = snappedLat != null && snappedLng != null;
        // Only the snapped point leaves for the geocoder: it is an outside service.
        String found = hasPoint ? townAt(userId, snappedLat, snappedLng) : null;
        String city = found == null && cityHint != null && !cityHint.isBlank() ? cityHint.trim() : found;

        new TransactionTemplate(transactionManager).executeWithoutResult(saving -> {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new IllegalArgumentException("User not found"));
            // The old town must not name a place the person has left.
            if (city != null || (hasPoint && moves(user, snappedLat, snappedLng))) user.setCity(city);
            if (hasPoint) {
                user.setLocationLat(snappedLat);
                user.setLocationLng(snappedLng);
            }
            userRepository.save(user);
        });
    }

    /** The town at a point, or null when nobody can say. The point is saved either way. */
    private String townAt(UUID userId, BigDecimal lat, BigDecimal lng) {
        try {
            return geocodingService.reverseGeocode(userId, lat.doubleValue(), lng.doubleValue());
        } catch (PlaceSearchUnavailableException | RateLimitException noAnswer) {
            return null;
        }
    }

    private static boolean moves(User user, BigDecimal lat, BigDecimal lng) {
        return user.getLocationLat() != null && user.getLocationLng() != null
                && (user.getLocationLat().compareTo(lat) != 0 || user.getLocationLng().compareTo(lng) != 0);
    }

    /** Show or hide this person's town on what other people see. Distances stay. */
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(cacheNames = {"discovery-elders", "discovery-helpers"}, allEntries = true)
    public void setTownHidden(UUID userId, boolean hidden) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        user.setTownHidden(hidden);
        userRepository.save(user);
    }

    @Transactional
    public void updatePhotoUrl(UUID userId, String photoUrl) {
        oneSaveAtATime(userId);
        ElderProfile elder = elderProfileRepository.findByUserId(userId).orElse(null);
        HelperProfile helper = helperProfileRepository.findByUserId(userId).orElse(null);
        if (elder != null) {
            deleteOldPhoto(userId, elder.getPhotoUrl());
            elder.setPhotoUrl(photoUrl);
            elderProfileRepository.save(elder);
        }
        if (helper != null) {
            deleteOldPhoto(userId, helper.getPhotoUrl());
            helper.setPhotoUrl(photoUrl);
            helperProfileRepository.save(helper);
        }
        if (elder != null || helper != null) {
            trustScoreService.recalculate(userId);
            return;
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        deleteOldPhoto(userId, user.getPhotoUrl());
        user.setPhotoUrl(photoUrl);
        userRepository.save(user);
    }

    private static boolean helpsPeople(User user) {
        return user.getRole() == UserRole.HELPER || user.getRole() == UserRole.BOTH;
    }

    /** A save writes every field back, so a photo that arrived meanwhile would be put back to the old one. */
    private void oneSaveAtATime(UUID userId) {
        connectionRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("profile", userId));
    }

    private void deleteOldPhoto(UUID userId, String oldUrl) {
        if (oldUrl != null) s3Service.deleteFile(userId, oldUrl);
    }

    /**
     * A family member has one profile, but the website and the phone app have saved it
     * in different places. The place saved last is kept, and the photo comes along.
     */
    private String onePhoto(UUID userId, String kept, String other) {
        if (kept == null) return other;
        if (!kept.equals(other)) deleteOldPhoto(userId, other);
        return kept;
    }

    private static String takeAccountPhoto(User user) {
        String photoUrl = user.getPhotoUrl();
        user.setPhotoUrl(null);
        return photoUrl;
    }

    @Transactional
    public ProfileResponse updatePhone(UUID userId, String phone) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        if (phone.equals(user.getPhone())) {
            return buildProfileResponse(user, null, null);
        }
        String number = PhoneNumbers.toSave(phone, user)
                .orElseThrow(() -> new IllegalArgumentException("Please check the phone number."));
        if (number.equals(user.getPhone())) {
            return buildProfileResponse(user, null, null);
        }
        phoneChangeRateLimiter.check(userId);
        if (userRepository.someoneElseHasPhone(PhoneNumbers.storedForms(number), userId)) {
            throw new IllegalArgumentException("This phone number is already registered.");
        }
        user.setPhone(number);
        user.setPhoneVerified(false);
        user.setPhoneOtp(null);
        user.setPhoneOtpFor(null);
        user.setPhoneOtpExpiresAt(null);
        userRepository.save(user);
        trustScoreService.recalculate(userId);
        return buildProfileResponse(user, null, null);
    }

    /** The calendar day it is where this member lives. */
    public java.time.LocalDate todayFor(UUID userId) {
        return com.towinly.common.service.MemberDay.today(userRepository.findById(userId).orElse(null));
    }

    /** The owner reading their own profile (GET /profile/me). */
    public ProfileResponse getProfile(UUID userId) {
        return getProfile(userId, userId);
    }

    /**
     * A profile as one viewer sees it. viewerId is the signed-in caller, or null
     * for an unauthenticated read; passing the subject's own id means self.
     */
    public ProfileResponse getProfile(UUID userId, UUID viewerId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        boolean isSelf = viewerId != null && viewerId.equals(userId);
        requireNoBlock(viewerId, userId, isSelf);

        ElderProfile elder = elderProfileRepository.findByUserId(userId).orElse(null);
        HelperProfile helper = helperProfileRepository.findByUserId(userId).orElse(null);

        return buildProfileResponse(user, elder, helper, isSelf,
                isSelf || socialsUnlocked(viewerId, userId));
    }

    /**
     * HARD-106: a block closes this read the way it already closes the chat, the help
     * request and every listing. Without it the family screens dropped a blocked helper's
     * card while the profile that card linked to still served her name, photo, bio and
     * trust score to the person she had cut off.
     *
     * The pair here is the two people in the read and nobody else, so this cuts contact
     * and never a third party's sight of anyone: an elder blocking a helper leaves her
     * family's read of that helper exactly as it was, which is a safeguarding surface and
     * not the blocker's to switch off.
     *
     * Refused with the sentence every other block gate throws, which names no block: the
     * blocked person is never told. It runs after the lookup above so an account that is
     * really gone still reads as gone, and before the profile rows so a refused read
     * loads nothing about the person it refuses.
     */
    private void requireNoBlock(UUID viewerId, UUID targetId, boolean isSelf) {
        // Nobody can block themselves, and /profile/me must never pay for a block query.
        if (isSelf || viewerId == null) return;
        if (blockService.isHidden(viewerId, targetId)) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }
    }

    /**
     * Facebook, Instagram and gender are the trust ladder's step 4. Only the owner, or
     * someone on a live friendship that has climbed to VERIFIED, gets them.
     *
     * ACTIVE (or PAUSED — a paused friendship keeps what it earned) is one
     * load-bearing half: a helper scoring 71+ opens a PENDING request already stamped
     * VERIFIED (ConnectionService.sendRequest), so a level-only test would be one
     * connection request away from handing a stranger the handles.
     *
     * Skipping FAMILY is the other, exactly as PassOnVisibilityService reads the same
     * question. A FAMILY row is a coordination chat that earns no trust points of its
     * own, but it can still carry a high level: FamilyStandingService.openHelperChat and
     * openFamilyMemberChat reopen a terminal row by stamping it FAMILY and ACTIVE, and
     * they set the trust level only when it is null. A friendship that once reached
     * TRUSTED therefore comes back as a coordination chat still holding TRUSTED, and
     * without this filter that chat would open somebody's handles.
     *
     * A block never reaches here: requireNoBlock has already refused the whole read.
     *
     * The pair is read as a list and not as one row. Two rows for one pair is an ordinary
     * outcome (see ConnectionRepository.findAllBetweenUsers), and any live row that
     * qualifies is enough: a stale declined row must not shut a real friendship out of
     * what it earned, and a single-row read threw on that pair instead of answering.
     */
    private boolean socialsUnlocked(UUID viewerId, UUID targetId) {
        if (viewerId == null) return false;
        return connectionRepository.findAllBetweenUsers(viewerId, targetId).stream()
                .filter(c -> ConnectionType.earnsTrust(c.getType()))
                .filter(c -> c.getStatus() == ConnectionStatus.ACTIVE
                        || c.getStatus() == ConnectionStatus.PAUSED)
                .anyMatch(c -> c.getCurrentTrustLevel() != null
                        && c.getCurrentTrustLevel().getValue() >= TrustLevel.VERIFIED.getValue());
    }

    private ProfileResponse buildProfileResponse(User user, ElderProfile elder, HelperProfile helper) {
        // The owner reading or saving their own profile: everything is theirs.
        return buildProfileResponse(user, elder, helper, true, true);
    }

    private ProfileResponse buildProfileResponse(User user, ElderProfile elder, HelperProfile helper,
                                                 boolean isSelf, boolean socialsVisible) {
        boolean idVerified = user.getVerificationStatus() == VerificationStatus.VERIFIED;
        int score = user.getTrustScore() != null ? (int) Math.round(user.getTrustScore()) : 0;
        // Email, phone, date of birth, sign-in metadata and an ID check that is
        // waiting or refused are the owner's business only — other users get the
        // public fields (name, bio, trust).
        ProfileResponse.ProfileResponseBuilder builder = ProfileResponse.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .email(isSelf ? user.getEmail() : null)
                // Default name from the linked Google account; overridden below once a profile exists
                .name(user.getFullName())
                .photoUrl(s3Service.presignedUrl(user.getPhotoUrl()))
                .authProvider(isSelf ? user.getAuthProvider() : null)
                .hasPassword(isSelf && user.getPasswordHash() != null)
                .role(user.getRole().name())
                .trustScore(score)
                .trustTier(TrustScoreService.tierFor(score))
                .verificationStatus((isSelf || idVerified ? user.getVerificationStatus() : VerificationStatus.NONE).name())
                .idVerified(idVerified)
                .phoneVerified(user.isPhoneVerified())
                .phone(isSelf ? user.getPhone() : null)
                .city(isSelf ? user.getCity() : user.cityForOthers())
                .townHidden(isSelf && user.isTownHidden())
                .dateOfBirth(isSelf && user.getDateOfBirth() != null ? user.getDateOfBirth().toString() : null);

        if (elder != null) {
            builder.name(elder.getName())
                    .age(Ages.shown(user, elder.getAge()))
                    .photoUrl(s3Service.presignedUrl(elder.getPhotoUrl()))
                    .bio(elder.getBio())
                    .interests(elder.getInterests())
                    .languages(elder.getLanguages())
                    .lookingFor(elder.getLookingFor().name())
                    .gender(socialsVisible && elder.getGender() != null ? elder.getGender().name() : null)
                    .facebookUrl(socialsVisible ? elder.getFacebookUrl() : null)
                    .instagramUrl(socialsVisible ? elder.getInstagramUrl() : null)
                    .occupation(elder.getOccupation());
        }

        if (helper != null) {
            // The elder profile's name comes first, as in DisplayNameResolver.
            if (elder == null || elder.getName() == null || elder.getName().isBlank()) builder.name(helper.getName());
            builder.age(Ages.shown(user, helper.getAge()))
                    .photoUrl(s3Service.presignedUrl(helper.getPhotoUrl()))
                    .bio(helper.getBio())
                    .languages(helper.getLanguages())
                    .skillsOffered(helper.getSkillsOffered())
                    .availabilityDays(helper.getAvailabilityDays())
                    .availabilityTimes(helper.getAvailabilityTimes())
                    .backgroundCheckStatus(helper.getBackgroundCheckStatus().name())
                    .hobbies(helper.getHobbies())
                    .occupation(helper.getOccupation())
                    .gender(socialsVisible && helper.getGender() != null ? helper.getGender().name() : null)
                    .facebookUrl(socialsVisible ? helper.getFacebookUrl() : null)
                    .instagramUrl(socialsVisible ? helper.getInstagramUrl() : null);
        }

        return builder.build();
    }
}
