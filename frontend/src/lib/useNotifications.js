import { useMemo, useSyncExternalStore } from 'react';
import { listMyConnections } from '../api/connections';
import { getFamilyAlerts } from '../api/family';
import { listMyApplications, listMyHelpRequests } from '../api/needs';
import { listKeyholderInvitations } from '../api/passon';
import { listMyReviews } from '../api/profile';
import { useLanguage } from '../i18n';
import { buildNotifications, waitsForMe } from './notificationFeed';

const FRESH_FOR_MS = 10_000;
const KEEP_OLD_TOKENS = 300;
const GIVE_UP_AFTER_MS = 10_000;
const EMPTY = { userId: null, sources: {}, loaded: false, failed: false, loadedAt: 0, seen: new Set() };

let state = EMPTY;
let running = null;
const listeners = new Set();

const subscribe = (listener) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};
const update = (changes) => {
  state = { ...state, ...changes };
  listeners.forEach(listener => listener());
};

const startedMark = (source) => `started:${source}`;
const isStartedMark = (token) => token.startsWith(startedMark(''));
const seenKey = (userId) => `towinly_seen_${userId}_notifications`;

function readSeen(userId) {
  try {
    const saved = JSON.parse(localStorage.getItem(seenKey(userId)));
    return new Set(Array.isArray(saved) ? saved : []);
  } catch {
    return new Set();
  }
}

function saveSeen(tokens, items) {
  const current = new Set(items.map(i => i.token));
  const isNeeded = (token) => current.has(token) || isStartedMark(token);
  const old = [...tokens].filter(t => !isNeeded(t)).slice(-KEEP_OLD_TOKENS);
  const kept = [...old, ...[...tokens].filter(isNeeded)];
  try {
    localStorage.setItem(seenKey(state.userId), JSON.stringify(kept));
  } catch { /* Storage is full or blocked: remembered until the page closes. */ }
  update({ seen: new Set(kept) });
}

window.addEventListener('storage', (event) => {
  if (state.userId && event.key === seenKey(state.userId)) update({ seen: readSeen(state.userId) });
});

function sourcesFor(role) {
  return {
    connections: listMyConnections,
    alerts: getFamilyAlerts,
    keys: listKeyholderInvitations,
    ...((role === 'ELDER' || role === 'BOTH') && { requests: listMyHelpRequests }),
    ...(role === 'HELPER' && { applications: listMyApplications }),
    ...(role !== 'FAMILY' && { reviews: listMyReviews }),
  };
}

function withTimeLimit(answer) {
  let timer;
  const tooLate = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error('No answer in time')), GIVE_UP_AFTER_MS);
  });
  return Promise.race([answer, tooLate]).finally(() => clearTimeout(timer));
}

const isNew = (item, seen) => !item.iDidThis && !seen.has(item.token)
  && (seen.has(startedMark(item.source)) || waitsForMe(item));

async function readAll(user) {
  const readers = Object.entries(sourcesFor(user.role));
  const answers = await Promise.allSettled(readers.map(([, read]) => withTimeLimit(read())));
  if (state.userId !== user.userId) return;
  const arrived = Object.fromEntries(readers
    .map(([name], i) => [name, answers[i]])
    .filter(([, answer]) => answer.status === 'fulfilled')
    .map(([name, answer]) => [name, answer.value]));
  const failed = answers.some(a => a.status === 'rejected');
  update({ sources: { ...state.sources, ...arrived }, loaded: true, failed, loadedAt: Date.now() });
  const seen = new Set([...state.seen, ...readSeen(user.userId)]);
  const firstTime = Object.keys(arrived).filter(source => !seen.has(startedMark(source)));
  if (!firstTime.length) return;
  const items = buildNotifications(state.sources, user.role);
  const oldNews = items.filter(i => firstTime.includes(i.source) && !isNew(i, seen)).map(i => i.token);
  saveSeen(new Set([...seen, ...oldNews, ...firstTime.map(startedMark)]), items);
}

/** Read every notification for this person. Skipped when read moments ago, unless `force` is true. */
export function loadNotifications(user, { force = false } = {}) {
  if (state.userId !== user.userId) {
    running = null;
    update({ ...EMPTY, userId: user.userId, seen: readSeen(user.userId) });
  }
  if (running) return running;
  if (!force && Date.now() - state.loadedAt < FRESH_FOR_MS) return Promise.resolve();
  const mine = readAll(user).finally(() => { if (running === mine) running = null; });
  running = mine;
  return mine;
}

/** Mark one notification as seen, so the count on the bell drops by one. */
export function markNotificationSeen(user, token) {
  if (state.userId !== user.userId) return;
  saveSeen(new Set([...state.seen, ...readSeen(user.userId), token]), buildNotifications(state.sources, user.role));
}

/** This person's notifications, newest first, each with `isNew`, plus how many are new. */
export function useNotifications(user) {
  const now = useSyncExternalStore(subscribe, () => state);
  const language = useLanguage();
  const mine = user && now.userId === user.userId ? now : EMPTY;
  const { sources, seen, loaded, failed } = mine;
  const role = user?.role;
  const items = useMemo(
    () => buildNotifications(sources, role).map(item => ({
      ...item, isNew: isNew(item, seen),
    })),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [sources, seen, role, language],
  );
  return { items, newCount: items.filter(i => i.isNew).length, loaded, failed };
}
