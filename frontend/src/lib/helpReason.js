import { tr } from '../i18n';

export function helpReason(friend, requests, seat = 'elder') {
  if (!requests) return null;
  const isTheirs = seat === 'helper'
    ? request => request.elderId === friend.otherUserId && request.myApplicationStatus === 'ACCEPTED'
    : request => (request.applications || []).some(a => a.helperId === friend.otherUserId && a.status === 'ACCEPTED');
  const shared = requests.filter(isTheirs);
  const current = shared.find(request => request.status === 'ASSIGNED');
  if (current) return `(${current.title})`;
  const finished = shared.find(request => request.status === 'COMPLETED');
  if (finished) return `(${tr('Helped with “{title}”', { title: finished.title })})`;
  if (friend.type === 'SERVICE') return `(${tr('Started from a help request')})`;
  return `(${tr('Friends')})`;
}
