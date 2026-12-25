import { parseServerDate } from './utils';
import { dateLocale, tr } from '../i18n';

const listOf = (value) => (Array.isArray(value) ? value : []);
const at = (iso) => parseServerDate(iso)?.getTime() ?? 0;

const WAITS_FOR_ME = new Set(['friend-request', 'message', 'applicant', 'keyholder-ask']);

const DAY_MS = 24 * 60 * 60 * 1000;

/** True for what still needs this person on a first visit: anything to answer, and an SOS from the last day. */
export const waitsForMe = (item) => WAITS_FOR_ME.has(item.kind)
  || (item.kind === 'family-sos' && Date.now() - item.at < DAY_MS);

const from = (source, items) => items.map(item => ({ ...item, source }));

function invitesPage(role) {
  if (role === 'FAMILY') return '/messages';
  return `/dashboard?tab=${role === 'HELPER' ? 'requests' : 'friends'}&fseg=invites`;
}

function friendPage(connection, role) {
  if (role === 'FAMILY' || connection.type === 'PEER') return `/messages/${connection.id}`;
  const group = connection.currentTrustLevel === 'TRUSTED' ? 'active' : 'building';
  return `/dashboard?tab=connections&${role === 'HELPER' ? 'eseg' : 'hseg'}=${group}`;
}

function friendItems(connections, role) {
  return connections.filter(c => c.type !== 'FAMILY').flatMap((c) => {
    if (c.status === 'PENDING' && !c.initiatedByMe) {
      return [{
        token: `conn:${c.id}:PENDING:${c.createdAt}`, kind: 'friend-request',
        title: tr('{otherUserName} wants to be your friend', { otherUserName: c.otherUserName }),
        body: c.requestMessage, at: at(c.createdAt), time: at(c.createdAt), href: invitesPage(role),
      }];
    }
    if (c.status === 'ACTIVE') {
      return [{
        token: `conn:${c.id}:ACTIVE:${c.createdAt}`, kind: 'friend-new', iDidThis: !c.initiatedByMe,
        title: tr('You and {otherUserName} are now friends', { otherUserName: c.otherUserName }),
        at: at(c.createdAt), href: friendPage(c, role),
      }];
    }
    return [];
  });
}

function messageItems(connections) {
  return connections
    .filter(c => (c.status === 'ACTIVE' || c.status === 'PAUSED') && c.unreadCount > 0)
    .map(c => ({
      token: `msg:${c.id}:${c.lastMessageAt ?? c.unreadCount}`, kind: 'message',
      title: c.unreadCount === 1
        ? tr('New message from {otherUserName}', { otherUserName: c.otherUserName })
        : tr('{unreadCount} new messages from {otherUserName}', { unreadCount: c.unreadCount, otherUserName: c.otherUserName }),
      body: c.lastMessagePreview, at: at(c.lastMessageAt), time: at(c.lastMessageAt),
      href: `/messages/${c.id}`,
    }));
}

function applicantItems(requests) {
  return requests.filter(n => n.status === 'OPEN').flatMap(n => listOf(n.applications)
    .filter(a => !a.status || a.status === 'PENDING')
    .map(a => ({
      token: `app:${n.id}:${a.helperId}`, kind: 'applicant',
      title: tr('{helperName} offered to help with "{title}"', { helperName: a.helperName, title: n.title }),
      body: a.message, at: at(n.createdAt), href: '/dashboard?tab=needs&nseg=OPEN',
    })));
}

function offerItems(applications) {
  return applications.flatMap((n) => {
    if (n.myApplicationStatus === 'ACCEPTED') {
      return [{
        token: `offer:${n.id}:ACCEPTED`, kind: 'offer-accepted',
        title: tr('{elderName} said yes to your offer on "{title}"', { elderName: n.elderName, title: n.title }),
        at: at(n.createdAt),
        href: `/dashboard?tab=browse&bseg=${n.status === 'COMPLETED' ? 'completed' : 'applied'}`,
      }];
    }
    if (n.myApplicationStatus === 'REJECTED') {
      return [{
        token: `offer:${n.id}:REJECTED`, kind: 'offer-declined',
        title: tr('"{title}" went to someone else this time', { title: n.title }),
        at: at(n.createdAt), href: '/dashboard?tab=browse',
      }];
    }
    return [];
  });
}

function alertTitle({ elderName, body }) {
  if (!body) return tr('{elderName} needs your attention', { elderName });
  if (!elderName || body.startsWith(`${elderName} `)) return body;
  return tr('{name}: {body}', { name: elderName, body });
}

function alertItems(alerts) {
  return alerts.map(a => ({
    token: `fam:${a.id}`, kind: a.type === 'SOS' ? 'family-sos' : 'family-alert',
    title: alertTitle(a), at: at(a.createdAt), time: at(a.createdAt), href: '/family-home?tab=news',
  }));
}

function keyItems(asks) {
  return asks.map(k => ({
    token: `key:${k.id}`, kind: 'keyholder-ask',
    title: tr('{ownerName} asked you to hold a key', { ownerName: k.ownerName }),
    at: Number.MAX_SAFE_INTEGER, href: '/family-home',
  }));
}

function reviewItems(reviews) {
  return reviews.map(r => ({
    token: `rev:${r.id}`, kind: 'review',
    title: tr('{reviewerName} wrote you a review', { reviewerName: r.reviewerName }),
    body: r.comment, at: at(r.createdAt), time: at(r.createdAt), href: '/profile',
  }));
}

/** Turn what each source answered into one list, newest first. `time` is set only when the server knows it. */
export function buildNotifications(sources, role) {
  const connections = listOf(sources.connections);
  return [
    ...from('connections', [...friendItems(connections, role), ...messageItems(connections)]),
    ...from('requests', applicantItems(listOf(sources.requests))),
    ...from('applications', offerItems(listOf(sources.applications))),
    ...from('alerts', alertItems(listOf(sources.alerts?.alerts))),
    ...from('keys', keyItems(listOf(sources.keys))),
    ...from('reviews', reviewItems(listOf(sources.reviews))),
  ].sort((a, b) => b.at - a.at);
}

/** How long ago, in a few letters: "now", "5m", "3h", "2d", then the date. */
export function timeAgo(ms) {
  if (!ms) return '';
  const mins = Math.floor((Date.now() - ms) / 60000);
  if (mins < 1) return tr('now');
  if (mins < 60) return tr('{mins}m', { mins });
  const hours = Math.floor(mins / 60);
  if (hours < 24) return tr('{hours}h', { hours });
  const days = Math.floor(hours / 24);
  if (days < 7) return tr('{days}d', { days });
  return new Date(ms).toLocaleDateString(dateLocale(), { month: 'short', day: 'numeric' });
}
