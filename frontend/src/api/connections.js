// Friendships as named functions (Rule 6), so a person or an agent asks for
// them the same way. Same calls as the phone app's src/api/connections.js.
import api from './axios';

/**
 * List the signed-in person's friendships, pending ones included.
 * @returns {Promise<Array<{id: string, otherUserId: string, status: string}>>} the friendships
 */
export async function listMyConnections() {
  const res = await api.get('/connections');
  return res?.data || [];
}

/**
 * Ask someone to be friends. The server says no (with a reason) when a
 * friendship already exists, a limit is reached, or the person is unavailable.
 * @param {string} targetUserId the person to ask
 * @returns {Promise<{id: string, status: string}>} the new, pending friendship
 */
export async function sendConnectionRequest(targetUserId) {
  const res = await api.post('/connections/request', { targetUserId });
  return res?.data;
}

/**
 * Find the live friendship (pending, active or on a break) with one person, if any.
 * @param {Array<{otherUserId: string, status: string}>} connections from listMyConnections
 * @param {string} userId the other person
 * @returns {object|null} that friendship, or null
 */
export function findLiveConnectionWith(connections, userId) {
  return connections.find(
    (c) => c.otherUserId === userId && ['ACTIVE', 'PENDING', 'PAUSED'].includes(c.status),
  ) || null;
}

/** Accept or decline a connection by ID and return the result. */
export async function respondToConnection(id, accept) {
  return (await api.post(`/connections/${id}/respond`, { accept })).data;
}

/** End the specified connection. */
export async function endConnection(id) {
  await api.delete(`/connections/${id}`);
}

/** Resume a paused friendship: trust steps and messages come back on. */
export async function resumeTrustSteps(id) {
  await api.post(`/trust/${id}/resume`);
}

/** Confirm the next trust step and return the new state. */
export async function confirmTrust(id) {
  return (await api.post(`/trust/${id}/confirm`)).data;
}

/** Submit review details and return the saved review. */
export async function submitReview(review) {
  return (await api.post('/reviews', review)).data;
}

async function discover(role, coords, radiusKm) {
  const query = coords ? `?lat=${coords.lat}&lng=${coords.lng}&radiusKm=${radiusKm}` : '';
  return (await api.get(`/discover/${role}${query}`)).data ?? [];
}

/** Return helpers near the given coordinates and radius in kilometres. */
export const discoverHelpers = (coords, radiusKm) => discover('helpers', coords, radiusKm);

/** Return elders near the given coordinates and radius in kilometres. */
export const discoverElders = (coords, radiusKm) => discover('elders', coords, radiusKm);

/** Set a connection's sharing preference and return the result. */
export async function setFamilyVisibility(id, visibility) {
  return (await api.post(`/connections/${id}/family-visibility`, visibility))?.data;
}
