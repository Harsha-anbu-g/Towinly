import { useEffect } from 'react';
import { Link } from 'react-router-dom';
import { AlertCircle, BadgeCheck, Bell, FileText, HandHeart, KeyRound, MessageCircle, Star, Users } from 'lucide-react';
import NavBar from '../components/NavBar';
import LoadFailed from '../components/LoadFailed';
import { useAuth } from '../context/useAuth';
import { NO_CAPTURE } from '../lib/analytics';
import { timeAgo } from '../lib/notificationFeed';
import { loadNotifications, markNotificationSeen, useNotifications } from '../lib/useNotifications';
import { tr } from '../i18n';

const ICONS = {
  'friend-request': Users,
  'friend-new': Users,
  message: MessageCircle,
  applicant: HandHeart,
  'offer-accepted': BadgeCheck,
  'offer-declined': FileText,
  'family-sos': AlertCircle,
  'family-alert': Bell,
  'keyholder-ask': KeyRound,
  review: Star,
};

function NotificationRow({ item, onOpen }) {
  const Icon = ICONS[item.kind] ?? Bell;
  const urgent = item.kind === 'family-sos';
  return (
    <li>
      <Link to={item.href} onClick={onOpen} className={item.isNew ? 'notice-row is-new' : 'notice-row'}>
        <span aria-hidden="true" className="notice-icon" style={{
          background: urgent ? 'var(--red-tint)' : 'var(--blue-wash)',
          color: urgent ? 'var(--danger-ink)' : 'var(--blue-deep)',
        }}>
          <Icon size={20} strokeWidth={2} />
        </span>
        <span style={{ flex: 1, minWidth: 0 }}>
          {item.isNew && <span className="sr-only">{tr('New')}. </span>}
          <span className="notice-title">{item.title}</span>
          {item.body && <span className="notice-body">{item.body}</span>}
        </span>
        {item.time > 0 && <span className="notice-time">{timeAgo(item.time)}</span>}
      </Link>
    </li>
  );
}

export default function Notifications() {
  const { user } = useAuth();
  const { items, loaded, failed } = useNotifications(user);
  const reload = () => loadNotifications(user, { force: true });

  useEffect(() => { loadNotifications(user, { force: true }); }, [user]);

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <NavBar />
      <main style={{ maxWidth: '640px', margin: '0 auto', padding: '32px 16px 64px' }}>
        <h1 style={{
          fontSize: 'var(--text-lg)', fontWeight: 400, color: 'var(--ink)',
          fontFamily: 'var(--font-display)', letterSpacing: '-0.02em', margin: '0 0 20px',
        }}>
          {tr('Notifications')}
        </h1>
        {loaded && failed && <LoadFailed onRetry={reload} />}
        {!loaded && <p role="status" style={{ fontSize: '16px', color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>}
        {loaded && !failed && items.length === 0 && (
          <p style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.5, margin: 0 }}>
            {tr('Nothing new right now. Friend requests, offers and messages will show up here.')}
          </p>
        )}
        {items.length > 0 && (
          <ul className={`notice-list ${NO_CAPTURE}`}>
            {items.map(item => (
              <NotificationRow key={item.token} item={item} onOpen={() => markNotificationSeen(user, item.token)} />
            ))}
          </ul>
        )}
      </main>
    </div>
  );
}
