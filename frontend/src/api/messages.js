import api from './axios';

/** Read a conversation page, reusing this thread’s rows on an unchanged response. */
export async function listMessages(id, family, previous, signal) {
  const url = `/messages/${id}?size=50${family ? '&channel=FAMILY_UPDATES' : ''}`;
  const response = await api.get(url, {
    signal,
    timeout: 15000,
    headers: previous?.etag ? { 'If-None-Match': previous.etag } : {},
    validateStatus: status => status === 304 || (status >= 200 && status < 300),
  });
  if (response.status === 304) return previous;
  return { rows: oldestFirst(response.data.content), total: response.data.totalElements ?? 0, etag: response.headers?.etag };
}

const oldestFirst = (rows) => [...(rows ?? [])].sort((a, b) => new Date(a.createdAt) - new Date(b.createdAt));

/** Read one older page of a conversation. Page 1 is the 50 messages before the newest 50. */
export async function listEarlierMessages(id, family, page) {
  const { data } = await api.get(`/messages/${id}?size=50&page=${page}${family ? '&channel=FAMILY_UPDATES' : ''}`, { timeout: 15000 });
  return oldestFirst(data.content);
}

/** Stamp incoming private messages as read and return once the server confirms. */
export async function markMessagesSeen(id) {
  await api.post(`/messages/${id}/seen`, undefined, { timeout: 15000 });
}

/** Send text to the selected channel and return the saved message. */
export async function sendMessage(id, family, content) {
  return (await api.post(`/messages/${id}/send${family ? '?channel=FAMILY_UPDATES' : ''}`, { content })).data;
}

/** Submit a report about one person and wait for confirmation. */
export async function reportUser(reportedUserId, form) {
  await api.post('/reports', { reportedUserId, ...form });
}

/** Read the other participant’s public profile. */
export async function getUserProfile(id) {
  return (await api.get(`/profile/${id}`)).data;
}

/** Return the number of conversations containing unread messages. */
export async function getUnreadMessageCount(signal) {
  return (await api.get('/messages/unread-count', { signal, timeout: 15000 })).data;
}

/** Return the latest family note page for a connection. */
export async function getLatestFamilyUpdate(id) {
  return (await api.get(`/messages/${id}?channel=FAMILY_UPDATES&size=1`))?.data;
}
