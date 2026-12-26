package com.towinly.emergency.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.PhoneNumbers;
import com.towinly.emergency.dto.EmergencyContactRequest;
import com.towinly.emergency.dto.EmergencyContactResponse;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.repository.EmergencyContactRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EmergencyContactService {

    private static final int MAX_CONTACTS = 3;
    private static final String PHONE_NOT_USABLE =
            "Please check the phone number. Add the country code, like +1 514 555 0123.";

    private final EmergencyContactRepository contactRepository;
    private final UserRepository userRepository;

    public List<EmergencyContactResponse> listContacts(UUID elderId) {
        User elder = userRepository.findById(elderId).orElse(null);
        return contactRepository.findByElderId(elderId).stream()
                .map(c -> toResponse(c, elder))
                .toList();
    }

    @Transactional
    public EmergencyContactResponse addContact(UUID elderId, EmergencyContactRequest request) {
        User elder = getElder(elderId);
        // Count, duplicate check and insert run one at a time per elder, so two
        // quick taps cannot pass the limit or save the same person twice.
        contactRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("emergency-contacts", elderId));
        String phone = PhoneNumbers.toSave(request.getPhone(), elder)
                .orElseThrow(() -> new IllegalArgumentException(PHONE_NOT_USABLE));
        for (EmergencyContact saved : contactRepository.findByElderId(elderId)) {
            if (PhoneNumbers.countryIsKnown(saved.getPhone(), elder)) {
                if (phone.equals(PhoneNumbers.toText(saved.getPhone(), elder).orElse(null))) {
                    throw new IllegalArgumentException("That number is already one of your emergency contacts.");
                }
            } else if (PhoneNumbers.isSameNumber(saved.getPhone(), phone)) {
                // The same number, now with its country code, takes the place of the one saved without it.
                contactRepository.delete(saved);
                contactRepository.flush();
            }
        }
        if (contactRepository.countByElderId(elderId) >= MAX_CONTACTS) {
            throw new IllegalStateException("Maximum of " + MAX_CONTACTS + " emergency contacts allowed");
        }
        EmergencyContact contact = EmergencyContact.builder()
                .elder(elder)
                .name(request.getName())
                .phone(phone)
                .relationship(request.getRelationship())
                .inactivityDays(request.getInactivityDays())
                .build();
        return toResponse(contactRepository.save(contact), elder);
    }

    @Transactional
    public void removeContact(UUID contactId, UUID elderId) {
        EmergencyContact contact = contactRepository.findById(contactId)
                .orElseThrow(() -> new IllegalArgumentException("Contact not found"));
        if (!contact.getElder().getId().equals(elderId)) {
            throw new IllegalStateException("Not your emergency contact");
        }
        contactRepository.delete(contact);
    }

    public List<EmergencyContact> getContactEntities(UUID elderId) {
        return contactRepository.findByElderId(elderId);
    }

    private User getElder(UUID elderId) {
        User user = userRepository.findById(elderId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        if (user.getRole() != UserRole.ELDER && user.getRole() != UserRole.BOTH) {
            throw new IllegalStateException("Only elders can have emergency contacts");
        }
        return user;
    }

    private EmergencyContactResponse toResponse(EmergencyContact c, User elder) {
        return EmergencyContactResponse.builder()
                .id(c.getId())
                .name(c.getName())
                .phone(c.getPhone())
                .relationship(c.getRelationship())
                .inactivityDays(c.getInactivityDays())
                .needsCountryCode(!PhoneNumbers.countryIsKnown(c.getPhone(), elder))
                .build();
    }
}
