const KEY = 'sos-pending';
const TOO_OLD_MS = 60 * 1000;

/**
 * Remember that an SOS is counting down, so a page reload cannot lose it.
 * @param {boolean} [onItsWay] true once the request has left this page
 */
export function rememberSos(userId, dueAt, onItsWay = false) {
  try {
    sessionStorage.setItem(KEY, JSON.stringify({ userId, dueAt, onItsWay }));
  } catch {
    return;
  }
}

/** Whether an SOS that was due then is too old to send now, after a closed tab or a sleeping computer. */
export function isTooOld(dueAt, now = Date.now()) {
  return now - dueAt > TOO_OLD_MS;
}

/** The SOS was answered, cancelled, or reported as not sent. */
export function forgetSos() {
  try {
    sessionStorage.removeItem(KEY);
  } catch {
    return;
  }
}

/**
 * The SOS that was left unfinished on this tab, if any.
 * @returns {{userId: string, dueAt: number, onItsWay: boolean, stale: boolean} | null}
 */
export function unfinishedSos(now = Date.now()) {
  try {
    const saved = JSON.parse(sessionStorage.getItem(KEY));
    if (!saved || !Number.isFinite(saved.dueAt)) return null;
    return { ...saved, onItsWay: saved.onItsWay === true, stale: isTooOld(saved.dueAt, now) };
  } catch {
    return null;
  }
}
