import Avatar from './ui/Avatar';
import MutualFriends from './MutualFriends';
import { tr } from '../i18n';
import Spoken from './Spoken';
import PersonLink from './PersonLink';

// One suggested person on Add Friends: who they are, how far, who you both
// know, and the one action. Shared by the helper, elder and helper-friend lists
// so the three never drift apart.
//
// The proof every large people site puts on a card: stars and how many
// reviews, the checks passed, and when they joined. (Trust points stay on the
// profile; two different ★ numbers on one card read as one.)
export function Proof({ person }) {
  const count = person.reviewCount || 0;
  const rating = count > 0 && person.averageRating != null
    ? (count === 1
      ? tr('{rating} (1 review)', { rating: person.averageRating })
      : tr('{rating} ({count} reviews)', { rating: person.averageRating, count }))
    : null;
  const check = (label) => (
    <span style={{ display: 'inline-flex', alignItems: 'center', gap: '4px', color: 'var(--green-deep)', fontWeight: 600 }}>
      <svg aria-hidden width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round">
        <polyline points="20 6 9 17 4 12" />
      </svg>
      {label}
    </span>
  );
  return (
    <p className="proof" style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '4px 12px', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '6px 0 0' }}>
      {rating
        ? <span style={{ display: 'inline-flex', alignItems: 'center', gap: '4px', fontWeight: 600, color: 'var(--ink)' }}><span aria-hidden className="star-lit">★</span>{rating}</span>
        : <span>{tr('No reviews yet.')}</span>}
      {person.idVerified && check(tr('ID verified'))}
      {person.phoneVerified && check(tr('Phone verified'))}
      {person.memberSinceYear != null && <span>{tr('Member since {year}', { year: person.memberSinceYear })}</span>}
    </p>
  );
}

// status: 'connected' | 'requested' | 'invited' | null. error: why the last try failed.
export default function DiscoverCard({ person, index = 0, fallbackName, tags = [], status, error, adding, onAdd, onView }) {
  const who = person.name || fallbackName;
  const pill = (text, color) => (
    <span style={{ fontSize: 'var(--text-xs)', background: 'var(--surface-2)', color, padding: '12px 18px', borderRadius: '9999px', fontWeight: 600, textAlign: 'center' }}>{text}</span>
  );
  return (
    <div style={{ background: 'var(--canvas)', borderRadius: '18px', padding: '20px', border: '1px solid var(--border)', animation: `fadeSlideUp 0.24s cubic-bezier(0.16, 1, 0.3, 1) ${index * 0.05}s both` }}>
      <div className="person" style={{ display: 'flex', flexWrap: 'wrap', gap: '14px', alignItems: 'flex-start' }}>
        <PersonLink userId={person.userId} photo><Avatar name={person.name} photoUrl={person.photoUrl} size={50} /></PersonLink>
        <div className="person-text" style={{ flex: '1 1 90px', minWidth: 0 }}>
          <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}>
            <p style={{ fontWeight: 600, fontSize: 'var(--text-base)', color: 'var(--ink)', margin: 0 }}><PersonLink userId={person.userId}>{who}</PersonLink></p>
            {person.age != null && (
              <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500 }}>{tr('Age {age}', { age: person.age })}</span>
            )}
          </div>
          {(person.city || person.distanceKm > 0) && (
            <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '4px 0 0' }}>
              {person.city}{person.city && person.distanceKm > 0 ? ' · ' : ''}{person.distanceKm > 0 ? tr('{km} km away', { km: Math.round(person.distanceKm * 10) / 10 }) : ''}
            </p>
          )}
          </div>
          <Proof person={person} />
          <div className="person-about">
          <MutualFriends person={person} />
          {person.bio && <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate-dark)', margin: '8px 0 0', lineHeight: 1.5 }}>{person.bio}</p>}
          {tags.length > 0 && (
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '6px', marginTop: '10px' }}>
              {tags.map(s => (
                <span key={s} style={{ fontSize: 'var(--text-xs)', fontWeight: 600, background: 'var(--surface-2)', color: 'var(--ink-slate)', padding: '4px 11px', borderRadius: '9999px' }}>{s}</span>
              ))}
            </div>
          )}
          </div>
        </div>
        <div className="card-actions person-do" style={{ display: 'flex', flexDirection: 'column', gap: '8px', alignItems: 'stretch', flexShrink: 0 }}>
          {status === 'connected' ? pill(tr('Friends'), 'var(--green-deep)')
            : status === 'requested' ? pill(tr('Requested'), 'var(--ink-slate)')
            : (
              <button onClick={onAdd} disabled={adding}
                style={{ minHeight: '44px', padding: '0 22px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer' }}>
                <Spoken words={status === 'invited' ? tr('Accept {name}', { name: who }) : `${tr('Add Friend')}, ${who}`}>
                  {adding ? tr('Sending…') : status === 'invited' ? tr('Accept') : tr('Add Friend')}
                </Spoken>
              </button>
            )}
          <button onClick={onView}
            style={{ height: '44px', padding: '0 14px', background: 'var(--canvas)', color: 'var(--ink-slate)', border: '1px solid var(--border)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer' }}>
            <Spoken words={`${tr('View Profile')}, ${who}`}>
              {tr('View Profile')}
            </Spoken>
          </button>
        </div>
      </div>
      {error && (
        <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--red-mid)', margin: '12px 0 0', lineHeight: 1.5 }}>{error}</p>
      )}
    </div>
  );
}
