package com.towinly.connection.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.UserRole;
import com.towinly.family.repository.FamilyLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * What kind of friendship two people have. Decided here from their family link and their
 * roles, never taken on trust from the client, and the same whether it begins with a friend
 * request or with an accepted offer of help.
 */
@Component
@RequiredArgsConstructor
public class ConnectionTypes {

    private final FamilyLinkRepository familyLinkRepository;

    public ConnectionType between(User a, User b, ConnectionType requested) {
        if (hasActiveFamilyLink(a.getId(), b.getId()) || hasActiveFamilyLink(b.getId(), a.getId())) {
            return ConnectionType.FAMILY;
        }
        if (justFriends(a.getRole(), b.getRole())) return ConnectionType.PEER;
        return requested == ConnectionType.SERVICE ? requested : ConnectionType.SOCIAL;
    }

    /** Two elders, or two people who are neither: nobody could start the trust steps, so they simply chat. */
    private static boolean justFriends(UserRole a, UserRole b) {
        if (a == null || b == null) return false;
        return (a == UserRole.ELDER && b == UserRole.ELDER) || (!isElder(a) && !isElder(b));
    }

    private static boolean isElder(UserRole role) {
        return role == UserRole.ELDER || role == UserRole.BOTH;
    }

    private boolean hasActiveFamilyLink(UUID elderId, UUID familyUserId) {
        return familyLinkRepository.findByElderIdAndFamilyUserId(elderId, familyUserId)
                .filter(l -> l.getStatus() == FamilyLinkStatus.ACTIVE)
                .isPresent();
    }
}
