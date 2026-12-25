import api from './axios';

/** Return everything Towinly holds about the signed-in person, in one object. */
export async function exportMyData() {
  return (await api.get('/account/export'))?.data;
}

/** Permanently delete the signed-in person's own account. There is no undo. */
export async function deleteMyAccount() {
  await api.delete('/account');
}
