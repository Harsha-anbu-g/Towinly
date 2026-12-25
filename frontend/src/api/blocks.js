import api from './axios';

/** Return the people the signed-in person has blocked, newest first. */
export async function listBlockedPeople() {
  return (await api.get('/blocks'))?.data ?? [];
}

/** Block one person. Neither of you sees the other's requests, messages or profile. */
export async function blockPerson(blockedUserId) {
  await api.post('/blocks', { blockedUserId });
}

/** Unblock one person. Safe to call when they were not blocked. */
export async function unblockPerson(blockedUserId) {
  await api.delete(`/blocks/${blockedUserId}`);
}
