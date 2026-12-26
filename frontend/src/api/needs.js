// Help requests as named functions (Rule 6). Same name and body as the phone
// app's src/api/needs.js, so the two clients agree with the server.
import api from './axios';

/**
 * Post a help request for the signed-in elder. It is open to helpers nearby at once.
 * @param {{title: string, description?: string|null, category: 'COMPANIONSHIP'|'TRANSPORTATION'|'ERRANDS'|'CLEANING'|'OTHER', urgency?: 'NORMAL'|'URGENT', locationLat?: number, locationLng?: number, onBehalfOfElderId?: string}} request
 * @returns {Promise<object>} the request as the server stored it
 */
export async function postHelpRequest({ title, description = null, category, urgency = 'NORMAL', locationLat, locationLng, onBehalfOfElderId } = {}) {
  if (!title || !String(title).trim()) throw new Error('postHelpRequest needs a title');
  if (!category) throw new Error('postHelpRequest needs a category');
  const body = { title, description, category, urgency };
  if (locationLat != null && locationLng != null) Object.assign(body, { locationLat, locationLng });
  if (onBehalfOfElderId) body.onBehalfOfElderId = onBehalfOfElderId;
  const res = await api.post('/needs', body);
  return res?.data;
}

/** Return the signed-in elder's requests. */
export async function listMyHelpRequests() {
  return (await api.get('/needs/mine?size=50')).data.content ?? [];
}

/** Find open requests near coordinates within a radius in kilometres, or all open requests. */
export async function findOpenRequests(coords, radiusKm) {
  const url = coords ? `/needs/nearby?lat=${coords.lat}&lng=${coords.lng}&radiusKm=${radiusKm}` : '/needs/open';
  return (await api.get(url)).data;
}

/** List applications made by the current helper. */
export async function listMyApplications() {
  return (await api.get('/needs/applications')).data;
}

/** Apply to a request by ID and return the response. */
export async function applyForHelpRequest(id) {
  return (await api.post(`/needs/${id}/apply`)).data;
}

/** Withdraw the current helper's application by request ID. */
export async function withdrawApplication(id) {
  await api.delete(`/needs/${id}/apply`);
}

/** Accept a helper for a request and return the response. */
export async function acceptApplication(id, helperId) {
  return (await api.post(`/needs/${id}/accept/${helperId}`)).data;
}

/** Complete a request by ID and return the response. */
export async function completeRequest(id) {
  return (await api.post(`/needs/${id}/complete`)).data;
}

/** Remove a request by ID. */
export async function deleteRequest(id) {
  await api.delete(`/needs/${id}`);
}
