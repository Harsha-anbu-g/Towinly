import api from './axios';

/** Return all connections for review. */
export async function listAdminConnections() {
  return (await api.get('/admin/connections'))?.data;
}

/** Return accounts for review. */
export async function listAdminUsers() {
  return (await api.get('/admin/users'))?.data;
}

/** Return feedback for review. */
export async function listAdminFeedback() {
  return (await api.get('/admin/feedback'))?.data;
}

/** Return abuse reports for review. */
export async function listAdminReports() {
  return (await api.get('/admin/reports'))?.data;
}

/** Return identity checks for review. */
export async function listAdminVerifications() {
  return (await api.get('/admin/verifications'))?.data;
}

/** Return messages for review. */
export async function listAdminMessages() {
  return (await api.get('/admin/messages'))?.data;
}

/** Return help requests for review. */
export async function listAdminRequests() {
  return (await api.get('/admin/needs'))?.data;
}

/** Return reviews, optionally limited to safety concerns. */
export async function listAdminReviews(safetyOnly) {
  return (await api.get(`/admin/reviews?safetyOnly=${safetyOnly}`))?.data;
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
