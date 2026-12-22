import api from './axios';

/** Return a session for the supplied credentials. */
export async function logInWithPassword(credentials) {
  return (await api.post('/auth/login', credentials))?.data;
}

/** Register an account and return its verification status. */
export async function registerAccount(account) {
  return (await api.post('/auth/register', account))?.data;
}

/** Change the password. Every old log-in ends, so this returns the new one: { token }. */
export async function changePassword(passwords) {
  return (await api.post('/auth/change-password', passwords))?.data;
}

/** Set the first password for a linked account and return confirmation. */
export async function setFirstPassword(password) {
  return (await api.post('/auth/set-password', password))?.data;
}

/** Send another verification email to the current user or the supplied address. */
export async function resendVerification(recipient) {
  const url = '/auth/resend-verification';
  const result = recipient ? await api.post(url, recipient) : await api.post(url);
  return result?.data;
}

/** Request a reset link for an email address and return confirmation. */
export async function requestPasswordReset(recipient) {
  return (await api.post('/auth/forgot-password', recipient))?.data;
}

/** Submit a reset token and new password and return confirmation. */
export async function resetPassword(reset) {
  return (await api.post('/auth/reset-password', reset))?.data;
}

/** Verify an email token and return the result. */
export async function verifyEmail(verification) {
  return (await api.post('/auth/verify-email', verification))?.data;
}

/** Upload an identity document and return the verification status. */
export async function submitIdentityDocument(form) {
  return (await api.post('/auth/verify-id', form, { headers: { 'Content-Type': 'multipart/form-data' } }))?.data;
}

/** Exchange a sign-in code for a session. */
export async function exchangeSignInCode(exchange) {
  return (await api.post('/auth/oauth/exchange', exchange))?.data;
}

/** Complete account setup and return the session. */
export async function completeSignIn(setup) {
  return (await api.post('/auth/oauth/complete', setup))?.data;
}
