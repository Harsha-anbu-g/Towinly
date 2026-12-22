// A family member's standing with their parent's helper, as named functions
// (Rule 6: every action is a callable function, never a path inside a button).
import api from './axios';

/**
 * Pause the family member's chat with their parent's helper.
 * @param {string} standingConnectionId the standing to pause
 * @returns {Promise<void>}
 */
export async function pauseFamilyStanding(standingConnectionId) {
  await api.post(`/family/standings/${standingConnectionId}/pause`);
}

/**
 * Resume a paused family standing with their parent's helper.
 * @param {string} standingConnectionId the standing to resume
 * @returns {Promise<void>}
 */
export async function resumeFamilyStanding(standingConnectionId) {
  await api.post(`/family/standings/${standingConnectionId}/resume`);
}

/**
 * Remove the family member's standing with their parent's helper.
 * @param {string} standingConnectionId the standing to remove
 * @returns {Promise<void>}
 */
export async function revokeFamilyStanding(standingConnectionId) {
  await api.post(`/family/standings/${standingConnectionId}/revoke`);
}

/**
 * Open (or create) the family member's chat with their parent's helper.
 * @param {string} standingConnectionId the standing whose chat to open
 * @returns {Promise<string>} the chat connection id to navigate to
 */
export async function openFamilyStandingChat(standingConnectionId) {
  const res = await api.post(`/family/standings/${standingConnectionId}/chat`);
  return res.data;
}

/** Read the signed-in family member’s shared journeys. */
export async function getFamilyJourney() {
  return (await api.get('/family/journey')).data;
}

/** Return the current user’s family links and pending invitations. */
export async function listFamilyLinks() {
  return (await api.get('/family/links')).data;
}

/** Return family connections visible to the current elder. */
export async function listFamilyConnections() {
  return (await api.get('/family/transparency')).data?.connections ?? [];
}

/** Return the family links behind this helper's friendships. */
export async function listFamilyBehindMe() {
  const entries = (await api.get('/family/behind-me')).data?.entries;
  return Array.isArray(entries) ? entries : [];
}

/** Return alerts for linked family members. */
export async function getFamilyAlerts() {
  return (await api.get('/family/alerts'))?.data;
}

/** Return the family's standing permissions. */
export async function getFamilyStandings() {
  return (await api.get('/family/standings'))?.data;
}

/** Return the chat ID for a linked relative. */
export async function openFamilyChat(elderId) {
  return (await api.post(`/family/chat/${elderId}`))?.data;
}

/** Unlink a family member by link ID and return confirmation. */
export async function removeFamilyLink(id) {
  return (await api.delete(`/family/links/${id}`))?.data;
}

/** Send a family invitation and return the result. */
export async function requestFamilyLink(request) {
  return (await api.post('/family/requests', request))?.data;
}

/** Accept or decline an invitation and return the result. */
export async function respondToFamilyInvite(id, decision) {
  return (await api.post(`/family/requests/${id}/respond`, decision))?.data;
}

/** Choose the primary family link and return confirmation. */
export async function choosePrimaryContact(id) {
  return (await api.post(`/family/links/${id}/primary`))?.data;
}

/** Request a permission for this link and return the result. */
export async function requestFamilyPower(id, request) {
  return (await api.post(`/family/links/${id}/power-requests`, request))?.data;
}

/** Accept or decline a permission request and return the result. */
export async function respondToPowerRequest(id, decision) {
  return (await api.post(`/family/power-requests/${id}/respond`, decision))?.data;
}

/** Save permissions for a family link and return its updated settings. */
export async function saveFamilyPermissions(id, permissions) {
  return (await api.put(`/family/links/${id}/powers`, permissions))?.data;
}
