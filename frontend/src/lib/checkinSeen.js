import { localToday } from './localDate';
import { readToken, savedToken } from './session';

const key = () => `towinly-checkin-seen-${readToken(savedToken())?.sub ?? 'anon'}`;

/** Remember that the person signed in saw the daily check-in page today. */
export function markCheckinSeen() {
  try { localStorage.setItem(key(), localToday()); } catch { return; }
}

/** Whether they already saw it today. */
export function checkinSeenToday() {
  try { return localStorage.getItem(key()) === localToday(); } catch { return false; }
}
