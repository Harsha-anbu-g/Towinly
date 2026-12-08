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
