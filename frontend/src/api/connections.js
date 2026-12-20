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
 * Find the live friendship (pending or active) with one person, if any.
 * @param {Array<{otherUserId: string, status: string}>} connections from listMyConnections
 * @param {string} userId the other person
 * @returns {object|null} that friendship, or null
 */
export function findLiveConnectionWith(connections, userId) {
  return connections.find(
    (c) => c.otherUserId === userId && (c.status === 'ACTIVE' || c.status === 'PENDING'),
  ) || null;
}
