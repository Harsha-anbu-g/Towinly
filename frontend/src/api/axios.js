import axios from 'axios';
import { attachIdempotencyKey, settleIdempotencyKey } from '../lib/idempotency';
import { hasSomethingToLose } from '../lib/leaveQuestion';
import { dropTabSession, noteSessionEnded, sessionToken, SIGNED_OUT_EVENT } from '../lib/session';
import { currentLanguage } from '../i18n';

const ANSWER_WITHIN_MS = 60000;
const UPLOAD_WITHIN_MS = 300000;

const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api',
  timeout: ANSWER_WITHIN_MS,
});

api.interceptors.request.use((config) => {
  if (config.data instanceof FormData) config.timeout = UPLOAD_WITHIN_MS;
  const token = sessionToken();
  if (token) config.headers.Authorization = `Bearer ${token}`;
  // The reader's chosen language, same as the app sends. A CORS-safelisted
  // header, so it adds no preflight.
  config.headers['Accept-Language'] = currentLanguage();
  // Writes carry an Idempotency-Key so a retry after a lost reply is answered
  // from the first attempt instead of saving the same thing twice.
  return attachIdempotencyKey(config);
});

// A 401 on a request that carried a token means the session is dead
// (expired or rejected) — log the user out so pages don't render silently
// empty. A 403 is different: the user IS authenticated but lacks an
// authority (e.g. an unverified email hitting a gated write). That must NOT
// log them out — the calling code / verify banner handles it.
api.interceptors.response.use(
  (res) => {
    settleIdempotencyKey(res.config, true);
    return res;
  },
  (error) => {
    settleIdempotencyKey(error?.config, false);
    const status = error?.response?.status;
    const sentWith = error?.config?.headers?.Authorization;
    // A late refusal of an older log-in must not end the newer one.
    const hadToken = !!sentWith && sentWith === `Bearer ${sessionToken()}`;
    const onAuthPage = ['/', '/login', '/register'].includes(window.location.pathname);
    if (status === 401 && hadToken && !onAuthPage) {
      dropTabSession();
      if (hasSomethingToLose()) {
        window.dispatchEvent(new Event(SIGNED_OUT_EVENT));
        return Promise.reject(error);
      }
      error.leavingPage = true;
      // Tell the login page why the user is suddenly here (H9: help recover from errors).
      noteSessionEnded();
      window.location.assign('/login');
    }
    return Promise.reject(error);
  }
);

export default api;
