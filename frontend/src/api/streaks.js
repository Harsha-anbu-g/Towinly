// The daily check-in as a named function (Rule 6). Same as the phone app's
// src/api/streaks.js.
import api from './axios';
import { localToday } from '../lib/localDate';

const onMyDay = () => ({ params: { date: localToday() } });

/**
 * Mark the signed-in elder as here today. A second call on the same day is not an
 * error: the server answers with alreadyCheckedIn=true.
 * @returns {Promise<{currentStreak: number, alreadyCheckedIn: boolean}>} today's streak
 */
export async function checkInToday() {
  const res = await api.post('/streaks/checkin', null, onMyDay());
  return res?.data;
}

/** Return the current check-in streak. */
export async function getMyStreak() {
  return (await api.get('/streaks/me', onMyDay()))?.data;
}
