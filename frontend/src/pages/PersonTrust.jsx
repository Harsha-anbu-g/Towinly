import { useCallback, useEffect, useState } from 'react';
import { Navigate, useParams } from 'react-router-dom';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import TrustBadge from '../components/TrustBadge';
import Avatar from '../components/ui/Avatar';
import { getUserProfile } from '../api/messages';
import { listUserReviews } from '../api/profile';
import { useAuth } from '../context/useAuth';
import { useGoBack } from '../lib/useGoBack';
import { tr } from '../i18n';

function Part({ label, hint, value }) {
  return (
    <li style={{ padding: '16px 0', borderTop: '1px solid var(--hairline)' }}>
      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', margin: 0 }}>{label}</p>
      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', lineHeight: 1.5, margin: '2px 0 0' }}>{hint}</p>
      {value && <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--trust-gold)', margin: '6px 0 0' }}>{value}</p>}
    </li>
  );
}

function reviewsLine(reviews) {
  const rated = reviews.filter(r => r.rating != null);
  if (rated.length === 0) return tr('No reviews yet.');
  const rating = Math.round((rated.reduce((sum, r) => sum + r.rating, 0) / rated.length) * 10) / 10;
  return rated.length === 1 ? tr('{rating} stars (1 review)', { rating }) : tr('{rating} stars ({count} reviews)', { rating, count: rated.length });
}

function PersonScore({ userId, own }) {
  const goBack = useGoBack(`/user/${userId}`);
  const [profile, setProfile] = useState(null);
  const [reviews, setReviews] = useState(null);
  const [failed, setFailed] = useState(false);

  const load = useCallback(() => {
    getUserProfile(userId).then(p => { setProfile(p); setFailed(false); }).catch(err => setFailed(err?.response?.status || true));
    listUserReviews(userId).then(r => setReviews(r || [])).catch(() => {});
  }, [userId]);

  useEffect(() => { load(); }, [load]);

  if (!own && [400, 404, 409].includes(failed)) return <Navigate to={`/user/${userId}`} replace />;

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <NavBar />
      <div className="page">
        <button type="button" className="page-back" onClick={goBack}>{tr('Back')}</button>
        <h1 className="page-title">{tr('Trust Score')}</h1>

        {!profile && !failed && <p role="status" style={{ color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>}
        {failed && (
          <div role="alert" style={{ background: 'var(--red-tint)', border: '1px solid var(--red-line)', borderRadius: '14px', padding: '16px 20px', fontSize: 'var(--text-sm)', color: 'var(--red-error)' }}>
            {tr('Could not load this trust score.')}
            <div style={{ marginTop: '12px' }}>
              <button type="button" className="ghost-btn" style={{ minHeight: '44px' }} onClick={load}>{tr('Try again')}</button>
            </div>
          </div>
        )}

        {profile && !failed && (
          <section style={{ background: 'var(--canvas)', border: '1px solid var(--border)', borderRadius: '18px', padding: '24px 28px 8px', maxWidth: '640px', marginTop: '16px' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
              <PersonLink userId={userId} photo>
                <Avatar name={profile.name} photoUrl={profile.photoUrl} size={48} />
              </PersonLink>
              <PersonLink userId={userId} style={{ fontSize: 'var(--text-lg)', color: 'var(--ink)' }}>
                {profile.name || tr('User')}
              </PersonLink>
            </div>
            <p style={{ fontFamily: 'var(--font-display)', fontSize: '46px', lineHeight: 1.1, color: 'var(--trust-gold)', margin: '16px 0 8px' }}>
              {profile.trustScore ?? 0}{' '}
              <span style={{ fontSize: 'var(--text-lg)' }}>{profile.trustScore === 1 ? tr('point') : tr('points')}</span>
            </p>
            <p style={{ margin: '0 0 16px' }}><TrustBadge tier={profile.trustTier} /></p>
            <ul style={{ listStyle: 'none', margin: 0, padding: 0 }}>
              {!own && <Part label={tr('Trust steps')} hint={tr('1 point for each step, up to 7 with each friend.')} />}
              {!own && <Part label={tr('Reviews')} hint={tr('1 point for each star, up to 5 from each friend.')} value={reviews && reviewsLine(reviews)} />}
              <Part
                label={tr('Profile')}
                hint={own ? tr('Up to 3 points.') : tr('Up to 3 points at the start, and up to 3 more with each friend.')}
                value={[profile.idVerified && tr('ID verified'), profile.phoneVerified && tr('Phone verified')].filter(Boolean).join(' · ')}
              />
            </ul>
            {!own && (
              <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', borderTop: '1px solid var(--hairline)', padding: '16px 0', margin: 0 }}>
                {tr('Only they can see the points for each part.')}
              </p>
            )}
          </section>
        )}
      </div>
    </div>
  );
}

export default function PersonTrust() {
  const { userId } = useParams();
  const { user } = useAuth() || {};
  const own = user?.userId?.toLowerCase() === userId.toLowerCase();
  if (own && user.role !== 'FAMILY') return <Navigate to="/trust" replace />;
  return <PersonScore key={userId} userId={userId} own={own} />;
}
