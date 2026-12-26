import api from './axios';

/** Get the two item counts and setup flag without reading the owner's writing. */
export async function getBoxSummary() {
  return (await api.get('/passon/summary')).data;
}

/** Return invitations to hold a key. */
export async function listKeyholderInvitations() {
  return (await api.get('/passon/keyholders/asked-of-me'))?.data;
}

/** Accept or decline a key request and return the result. */
export async function respondToKeyholderInvitation(id, decision) {
  return (await api.post(`/passon/keyholders/${id}/respond`, decision))?.data;
}

/** Return the boxes this person has agreed to hold a key for. */
export async function listKeysIHold() {
  return (await api.get('/passon/keyholders/held-by-me'))?.data;
}

/** Stop holding one key. The owner sees that this person has stepped back. */
export async function giveKeyBack(id) {
  return (await api.post(`/passon/keyholders/${id}/resign`))?.data;
}

/** Return the people holding keys for this account. */
export async function listKeyholders() {
  return (await api.get('/passon/keyholders'))?.data;
}

/** Return the owner's stories and letters. */
export async function getMyBoxes() {
  return (await api.get('/passon/mine'))?.data;
}

/** Return sealed entries without their contents. */
export async function listSealedItems() {
  return (await api.get('/passon/sealed'))?.data;
}

/** Return the owner's box settings. */
export async function getBoxSetup() {
  return (await api.get('/passon/setup'))?.data;
}

/** Return the printable key sheet. */
export async function getKeySheet() {
  return (await api.get('/passon/sheet'))?.data;
}

/** Mark the key sheet saved and return confirmation. */
export async function confirmKeySheetSaved() {
  return (await api.post('/passon/sheet/saved'))?.data;
}

/** Return the box shared by this owner. */
export async function getSharedBox(ownerId) {
  return (await api.get(`/passon/from/${ownerId}`))?.data;
}

/** Apply the owner's release settings and return the result. */
export async function armBoxes(settings) {
  return (await api.post('/passon/arm', settings))?.data;
}

/** Cancel the scheduled release and return the result. */
export async function undoBoxRelease() {
  return (await api.post('/passon/undo'))?.data;
}

/** Save a story or letter and return the result. */
export async function createBoxItem(item) {
  return (await api.post('/passon/items', item))?.data;
}

/** Update a story or letter by ID and return the result. */
export async function updateBoxItem(id, item) {
  return (await api.put(`/passon/items/${id}`, item))?.data;
}

/** Remove a story or letter by ID and return confirmation. */
export async function deleteBoxItem(id) {
  return (await api.delete(`/passon/items/${id}`))?.data;
}

/** Save a sealed entry and return the result. */
export async function createSealedItem(item) {
  return (await api.post('/passon/sealed', item))?.data;
}

/** Unlock one sealed entry with a password and return its contents. */
export async function revealSealedItem(id, credentials) {
  return (await api.post(`/passon/sealed/${id}/reveal`, credentials))?.data;
}

/** Remove a sealed entry by ID and return confirmation. */
export async function deleteSealedItem(id) {
  return (await api.delete(`/passon/sealed/${id}`))?.data;
}
