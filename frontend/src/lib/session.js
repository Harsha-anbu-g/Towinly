const TOKEN = 'token';
const TAB_PERSON = 'tab-person';
const SESSION_ENDED = 'sessionExpired';
const APP_TOKEN = 'towin-token';
const GOOGLE_START = 'google-sign-in-started';
const GOOGLE_START_LASTS_MS = 15 * 60 * 1000;

let tabToken = null;
let opened = false;

/** What a log-in says about its owner, or null when it cannot be read. */
export function readToken(token) {
  try {
    return JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
  } catch {
    return null;
  }
}

const store = {
  read(key) {
    try { return localStorage.getItem(key); } catch { return null; }
  },
  write(key, value) {
    try { localStorage.setItem(key, value); } catch { return; }
  },
  remove(key) {
    try { localStorage.removeItem(key); } catch { return; }
  },
};

/** The log-in saved in this browser. Where the browser saves nothing, this tab's own. */
export function savedToken() {
  try { return localStorage.getItem(TOKEN); } catch { return tabToken; }
}

const personIn = (token) => readToken(token)?.sub ?? null;

/** Who this tab belongs to. Only the person is kept here, never their log-in. */
const tabPerson = {
  read() {
    try { return sessionStorage.getItem(TAB_PERSON); } catch { return null; }
  },
  write(person) {
    try {
      if (person) sessionStorage.setItem(TAB_PERSON, person);
      else sessionStorage.removeItem(TAB_PERSON);
    } catch {
      return;
    }
  },
};

function keepOnThisTab(token) {
  opened = true;
  tabToken = token;
  tabPerson.write(token && personIn(token));
}

/**
 * The log-in this tab works with. It stays the same when another tab logs in as
 * someone else, so nothing leaves this page in a name it does not show. Once this
 * tab is logged out it has none, whoever logs in elsewhere.
 */
export function sessionToken() {
  return opened ? tabToken : savedToken();
}

/**
 * Read the saved log-in when the page opens, and keep this tab on it. When it is not
 * the person this tab was showing, the tab opens logged out and the log-in page says so.
 */
export function openSession() {
  if (opened) return tabToken;
  const shared = savedToken();
  const before = tabPerson.read();
  if (before && before !== personIn(shared)) {
    leaveSession();
    if (shared) noteSessionEnded();
    return null;
  }
  keepOnThisTab(shared);
  return tabToken;
}

/** Let the log-in page say why the person is there. */
export function noteSessionEnded() {
  try {
    sessionStorage.setItem(SESSION_ENDED, '1');
  } catch {
    return;
  }
}

/** Whether to say why the person is on the log-in page. Said once. */
export function takeSessionEnded() {
  try {
    const ended = sessionStorage.getItem(SESSION_ENDED) !== null;
    sessionStorage.removeItem(SESSION_ENDED);
    return ended;
  } catch {
    return false;
  }
}

/** Move this tab to a newer log-in of the same person, made on another tab. */
export function renewSession(token) {
  keepOnThisTab(token);
}

/**
 * End this tab's log-in after it ended elsewhere, leaving the saved one as it is. The tab
 * still remembers its person, so it never opens as someone who logged in since.
 */
export function leaveSession() {
  opened = true;
  tabToken = null;
}

/** Forget what this tab was, as a newly opened one would. For tests. */
export function resetTab() {
  keepOnThisTab(null);
  opened = false;
}

/** Keep the session. A phone web app signed in on this browser moves to the same account. */
export function storeSession(token) {
  const me = personIn(token);
  const shared = savedToken();
  const wasMe = me !== null && personIn(tabToken) === me;
  keepOnThisTab(token);
  takeSessionEnded();
  // A new password here must not take over the log-in of someone on another tab.
  if (wasMe && shared && personIn(shared) !== me) return;
  store.write(TOKEN, token);
  if (store.read(APP_TOKEN)) store.write(APP_TOKEN, token);
}

function forgetSavedLogIn() {
  store.remove(TOKEN);
  store.remove(APP_TOKEN);
}

/** Sign this browser out of the website and of the phone web app at /app. */
export function clearSession() {
  keepOnThisTab(null);
  forgetSavedLogIn();
}

/** End this tab's session only, leaving someone who logged in on another tab as they are. */
export function dropTabSession() {
  const someoneElseIsIn = tabToken !== null && savedToken() !== tabToken;
  leaveSession();
  if (!someoneElseIsIn) forgetSavedLogIn();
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
