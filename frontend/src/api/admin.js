import api from './axios';

const PAGE_SIZE = 100;
/** The most rows one admin list holds. */
export const ADMIN_LIST_LIMIT = 2000;

/** Read every page of an admin list, newest first, up to ADMIN_LIST_LIMIT rows. */
async function readAllPages(url, params = {}) {
  const rows = new Map();
  for (let page = 0; page < ADMIN_LIST_LIMIT / PAGE_SIZE; page += 1) {
    const data = (await api.get(url, { params: { ...params, page, size: PAGE_SIZE } }))?.data ?? [];
    data.forEach((row) => rows.set(row.id ?? row.userId, row));
    if (data.length < PAGE_SIZE) break;
  }
  return [...rows.values()];
}

/** Return all connections for review. */
export async function listAdminConnections() {
  return readAllPages('/admin/connections');
}

/** Return accounts for review. */
export async function listAdminUsers() {
  return readAllPages('/admin/users');
}

/** Return feedback for review. */
export async function listAdminFeedback() {
  return readAllPages('/admin/feedback');
}

/** Return abuse reports for review. */
export async function listAdminReports() {
  return readAllPages('/admin/reports');
}

/** Return identity checks for review. */
export async function listAdminVerifications() {
  return readAllPages('/admin/verifications');
}

/** Return messages for review. */
export async function listAdminMessages() {
  return readAllPages('/admin/messages');
}

/** Return help requests for review. */
export async function listAdminRequests() {
  return readAllPages('/admin/needs');
}

/** Return reviews, optionally limited to safety concerns. */
export async function listAdminReviews(safetyOnly) {
  return readAllPages('/admin/reviews', { safetyOnly: !!safetyOnly });
}

/** Return what deleting this account would affect. */
export async function previewAccountDeletion(userId) {
  return (await api.get(`/admin/users/${userId}/delete-preview`))?.data;
}

/** Delete the selected account and return confirmation. */
export async function deleteAdminUser(userId) {
  return (await api.delete(`/admin/users/${userId}`))?.data;
}

/** Delete a connection by ID and return confirmation. */
export async function deleteAdminConnection(id) {
  return (await api.delete(`/admin/connections/${id}`))?.data;
}

/** Delete a report by ID and return confirmation. */
export async function deleteAdminReport(id) {
  return (await api.delete(`/admin/reports/${id}`))?.data;
}

/** Delete a review by ID and return confirmation. */
export async function deleteAdminReview(id) {
  return (await api.delete(`/admin/reviews/${id}`))?.data;
}

/** Delete a message by ID and return confirmation. */
export async function deleteAdminMessage(id) {
  return (await api.delete(`/admin/messages/${id}`))?.data;
}

/** Delete a help request by ID and return confirmation. */
export async function deleteAdminRequest(id) {
  return (await api.delete(`/admin/needs/${id}`))?.data;
}

/** Remove a user's photo and return confirmation. */
export async function deleteAdminPhoto(userId) {
  return (await api.delete(`/admin/users/${userId}/photo`))?.data;
}

/** Restore the sample accounts and return the result. */
export async function resetDemoAccounts() {
  return (await api.post('/admin/demo/reset'))?.data;
}

/** Suspend the selected account and return the result. */
export async function suspendAccount(userId) {
  return (await api.put(`/admin/users/${userId}/suspend`))?.data;
}

/** Lift an account suspension and return the result. */
export async function restoreAccount(userId) {
  return (await api.put(`/admin/users/${userId}/unsuspend`))?.data;
}

/** Approve the identity check for a user and return the result. */
export async function approveVerification(userId) {
  return (await api.put(`/admin/verifications/${userId}/approve`))?.data;
}

/** Reject the identity check for a user and return the result. */
export async function rejectVerification(userId) {
  return (await api.put(`/admin/verifications/${userId}/reject`))?.data;
}
