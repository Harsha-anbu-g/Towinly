package com.towinly.emergency.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.repository.UserRepository;
import com.towinly.emergency.dto.EmergencyContactRequest;
import com.towinly.emergency.dto.EmergencyContactResponse;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.repository.EmergencyContactRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmergencyContactServiceTest {

    @Mock EmergencyContactRepository contactRepository;
    @Mock UserRepository userRepository;
    @InjectMocks EmergencyContactService contactService;

    private User elder;

    @BeforeEach
    void setUp() {
        elder = User.builder().id(UUID.randomUUID()).role(UserRole.ELDER).build();
    }

    @Test
    void shouldAddContact() {
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        when(contactRepository.countByElderId(elder.getId())).thenReturn(0L);
        EmergencyContact saved = EmergencyContact.builder()
                .id(UUID.randomUUID())
                .elder(elder)
                .name("Jane Doe")
                .phone("+15145550123")
                .relationship("daughter")
                .inactivityDays(5)
                .build();
        when(contactRepository.save(any())).thenReturn(saved);

        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Jane Doe");
        req.setPhone("+15145550123");
        req.setRelationship("daughter");

        EmergencyContactResponse result = contactService.addContact(elder.getId(), req);

        assertThat(result.getName()).isEqualTo("Jane Doe");
        assertThat(result.getPhone()).isEqualTo("+15145550123");
    }

    @Test
    void shouldRejectWhenMaxContactsReached() {
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        when(contactRepository.countByElderId(elder.getId())).thenReturn(3L);

        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Extra Contact");
        req.setPhone("+9999999999");

        assertThatThrownBy(() -> contactService.addContact(elder.getId(), req))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Maximum");
    }

    @Test
    void shouldRejectNonElder() {
        User helper = User.builder().id(UUID.randomUUID()).role(UserRole.HELPER).build();
        when(userRepository.findById(helper.getId())).thenReturn(Optional.of(helper));

        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Someone");
        req.setPhone("+1111111111");

        assertThatThrownBy(() -> contactService.addContact(helper.getId(), req))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Only elders");
    }

    @Test
    void shouldRemoveContact() {
        EmergencyContact contact = EmergencyContact.builder()
                .id(UUID.randomUUID())
                .elder(elder)
                .name("Jane")
                .phone("+15145550123")
                .build();
        when(contactRepository.findById(contact.getId())).thenReturn(Optional.of(contact));

        contactService.removeContact(contact.getId(), elder.getId());

        verify(contactRepository).delete(contact);
    }

    @Test
    void shouldRejectRemoveByWrongUser() {
        UUID stranger = UUID.randomUUID();
        EmergencyContact contact = EmergencyContact.builder()
                .id(UUID.randomUUID())
                .elder(elder)
                .name("Jane")
                .phone("+15145550123")
                .build();
        when(contactRepository.findById(contact.getId())).thenReturn(Optional.of(contact));

        assertThatThrownBy(() -> contactService.removeContact(contact.getId(), stranger))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldListContacts() {
        EmergencyContact c = EmergencyContact.builder()
                .id(UUID.randomUUID()).elder(elder).name("Jane").phone("+1").build();
        when(contactRepository.findByElderId(elder.getId())).thenReturn(List.of(c));

        List<EmergencyContactResponse> result = contactService.listContacts(elder.getId());

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getName()).isEqualTo("Jane");
    }

    @Test
    void asksForTheCountryCodeInsteadOfGuessingBetweenTwoCountries() {
        elder.setPhone("9876543210");
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Priya");
        req.setPhone("98765 43210");

        assertThatThrownBy(() -> contactService.addContact(elder.getId(), req))
                .hasMessageContaining("Add the country code");
    }

    @Test
    void saysWhichSavedNumbersNoTextCanReach() {
        EmergencyContact unclear = EmergencyContact.builder().id(UUID.randomUUID()).elder(elder).name("Jane").phone("647 555 0123").build();
        EmergencyContact full = EmergencyContact.builder().id(UUID.randomUUID()).elder(elder).name("Priya").phone("+16475550123").build();
        elder.setPhone(null);
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        when(contactRepository.findByElderId(elder.getId())).thenReturn(List.of(unclear, full));

        assertThat(contactService.listContacts(elder.getId())).extracting(EmergencyContactResponse::isNeedsCountryCode)
                .containsExactly(true, false);
    }

    @Test
    void addingANumberAgainWithItsCountryCodeReplacesTheOneNoTextCouldReach() {
        EmergencyContact unclear = EmergencyContact.builder().id(UUID.randomUUID()).elder(elder).name("Jane").phone("647 555 0123").build();
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        when(contactRepository.findByElderId(elder.getId())).thenReturn(List.of(unclear));
        when(contactRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Jane");
        req.setPhone("+1 647 555 0123");

        assertThat(contactService.addContact(elder.getId(), req).getPhone()).isEqualTo("+16475550123");
        verify(contactRepository).delete(unclear);
    }

    @Test
    void aNumberWhoseCountryIsAGuessAsksForItsCodeAndCanBeAddedAgainWithIt() {
        EmergencyContact guessed = EmergencyContact.builder().id(UUID.randomUUID()).elder(elder).name("Jane").phone("514 555 0123").build();
        elder.setPhone(null);
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        when(contactRepository.findByElderId(elder.getId())).thenReturn(List.of(guessed));
        when(contactRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Jane");
        req.setPhone("+1 514 555 0123");

        assertThat(contactService.listContacts(elder.getId()).get(0).isNeedsCountryCode()).isTrue();
        assertThat(contactService.addContact(elder.getId(), req).getPhone()).isEqualTo("+15145550123");
        verify(contactRepository).delete(guessed);
    }

    @Test
    void aNewContactNeverRemovesAnotherOneWhoseCountryIsUnclear() {
        EmergencyContact unclear = EmergencyContact.builder().id(UUID.randomUUID()).elder(elder).name("Jane").phone("647 555 0123").build();
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        when(contactRepository.findByElderId(elder.getId())).thenReturn(List.of(unclear));
        when(contactRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Tom");
        req.setPhone("+1 647 555 0124");

        contactService.addContact(elder.getId(), req);

        verify(contactRepository, never()).delete(any());
    }

    @Test
    void aContactSavedWithoutAPlusIsSeenAsTheSameNumber() {
        elder.setPhone("+15145550199");
        EmergencyContact saved = EmergencyContact.builder().id(UUID.randomUUID()).elder(elder).name("Jane").phone("647 555 0123").build();
        when(userRepository.findById(elder.getId())).thenReturn(Optional.of(elder));
        when(contactRepository.findByElderId(elder.getId())).thenReturn(List.of(saved));
        EmergencyContactRequest req = new EmergencyContactRequest();
        req.setName("Jane");
        req.setPhone("+1 647 555 0123");

        assertThatThrownBy(() -> contactService.addContact(elder.getId(), req))
                .hasMessage("That number is already one of your emergency contacts.");
        verify(contactRepository, never()).save(any());
    }
}
