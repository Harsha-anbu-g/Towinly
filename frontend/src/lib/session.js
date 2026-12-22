const TOKEN = 'token';
const APP_TOKEN = 'towin-token';
const GOOGLE_START = 'google-sign-in-started';
const GOOGLE_START_LASTS_MS = 15 * 60 * 1000;

let tabToken = null;
let opened = false;

/**
 * The log-in this tab works with. It stays the same when another tab logs in as
 * someone else, so nothing leaves this page in a name it does not show. Once this
 * tab is logged out it has none, whoever logs in elsewhere.
 */
export function sessionToken() {
  return opened ? tabToken : localStorage.getItem(TOKEN);
}

/** Read the saved log-in when the page opens, and keep this tab on it. */
export function openSession() {
  opened = true;
  tabToken = localStorage.getItem(TOKEN);
  return tabToken;
}

/** Keep the session. A phone web app signed in on this browser moves to the same account. */
export function storeSession(token) {
  opened = true;
  tabToken = token;
  localStorage.setItem(TOKEN, token);
  if (localStorage.getItem(APP_TOKEN)) localStorage.setItem(APP_TOKEN, token);
}

/** Sign this browser out of the website and of the phone web app at /app. */
export function clearSession() {
  opened = true;
  tabToken = null;
  localStorage.removeItem(TOKEN);
  localStorage.removeItem(APP_TOKEN);
}

/** End this tab's session only, leaving someone who logged in on another tab as they are. */
export function dropTabSession() {
  const someoneElseIsIn = tabToken !== null && localStorage.getItem(TOKEN) !== tabToken;
  if (someoneElseIsIn) tabToken = null;
  else clearSession();
}

/** Fired when the session ended but the page stays open because something is half written on it. */
export const SIGNED_OUT_EVENT = 'towinly:signed-out';

const typedBoxes = new WeakSet();
const NOT_WRITING = ['password', 'search', 'checkbox', 'radio', 'file', 'range'];
document.addEventListener('input', (event) => typedBoxes.add(event.target), true);

/** Whether the page, or one part of it, holds words someone typed and has not sent. */
export function hasUnsavedWriting(within = document) {
  return [...(within?.querySelectorAll('textarea, input') ?? [])]
    .some((box) => typedBoxes.has(box) && !NOT_WRITING.includes(box.type) && box.value.trim());
}

/** Note that this browser went to Google. The phone web app writes the same key. */
export function markGoogleStart() {
  try {
    localStorage.setItem(GOOGLE_START, String(Date.now()));
  } catch {
    return;
  }
}

/** Whether this browser went to Google in the last 15 minutes. */
export function startedGoogleHere() {
  try {
    const age = Date.now() - Number(localStorage.getItem(GOOGLE_START));
    return age >= 0 && age < GOOGLE_START_LASTS_MS;
  } catch {
    return false;
  }
}

export function clearGoogleStart() {
  try {
    localStorage.removeItem(GOOGLE_START);
  } catch {
    return;
  }
}
