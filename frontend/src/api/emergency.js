// The SOS request as one named function, so both SOS buttons send it the same way.
import api from './axios';

// A stalled connection must end in a message, not an endless "Sending…".
// Same limit the phone app gives every request (its src/api/client.js).
export const SOS_TIMEOUT_MS = 15000;

/**
 * Send an SOS for the signed-in person: text their emergency contacts and
 * alert their family in Towinly.
 * @returns {Promise<{contactsTexted: number, contactsTotal: number, familyAlerted: boolean}>}
 *   who was reached. Rejects when nobody was, and when no answer came in time.
 */
export async function sendSos() {
  const res = await api.post('/emergency/sos', null, { timeout: SOS_TIMEOUT_MS });
  return res.data;
}

/** Return the signed-in person's emergency contacts. */
export async function listEmergencyContacts() {
  return (await api.get('/emergency/contacts'))?.data;
}

/** Add a contact with an inactivity threshold and return the saved contact. */
export async function addEmergencyContact(contact) {
  return (await api.post('/emergency/contacts', contact))?.data;
}

/** Remove an emergency contact by ID and return confirmation. */
export async function deleteEmergencyContact(id) {
  return (await api.delete(`/emergency/contacts/${id}`))?.data;
}
