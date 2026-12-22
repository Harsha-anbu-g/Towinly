import { tr } from '../i18n';
const SFT = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;
// Kept days are trust green since 2026-11-15 (owner pick: match the app).
const SKY = 'var(--trust-gold)';

// The last seven days, ending today, marking which fall inside the current
// run. Derived from currentStreak + lastCheckinDate since the backend keeps no
// per-day history. A rolling window keeps a 7-day run looking like seven days
// whatever weekday it is.
function buildWeek(streak) {
  const labels = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];
  const today = new Date();
  today.setHours(0, 0, 0, 0);

  const current = streak?.currentStreak ?? 0;
  const last = streak?.lastCheckinDate ? new Date(`${streak.lastCheckinDate}T00:00:00`) : null;
  let runStart = null;
  if (last && current > 0) {
    runStart = new Date(last);
    runStart.setDate(last.getDate() - (current - 1));
  }

  return Array.from({ length: 7 }, (_, i) => {
    const d = new Date(today);
    d.setDate(today.getDate() - (6 - i));
    const isToday = i === 6;
    const done = !!(runStart && last && d >= runStart && d <= last);
    return { label: labels[(d.getDay() + 6) % 7], done, today: isToday && !done };
  });
}

/**
 * The run of days behind a check-in. Sits BELOW the button and the family note:
 * keeping a streak is the reward, not the reason — the reason is that her
 * family get to see she is alright.
 *
 * There is deliberately no flame here. A burning flame is the wrong picture for
 * a signal that means "I am well", and it was the loudest thing on the page.
 */
export default function StreakCard({ streak, loading, justCheckedIn }) {
  const week = buildWeek(streak);

  return (
    <div className="streak-card" style={{
      background: 'var(--canvas)', borderRadius: '18px',
      border: '1px solid var(--border)', padding: '22px 28px',
      textAlign: 'center', marginBottom: '18px',
    }}>
      {loading ? (
        <p style={{ fontSize: '16px', color: 'var(--ink-4)' }}>{tr('Loading…')}</p>
      ) : (
        <>
          <p
            key={justCheckedIn ? 'checked' : 'idle'}
            className={`streak-number${justCheckedIn ? ' checkin-pop' : ''}`}
            style={{
              fontFamily: 'var(--font-display)', fontSize: '56px', fontWeight: 400,
              color: 'var(--ink)', lineHeight: 1, margin: '0 0 4px',
              letterSpacing: '-0.02em',
            }}
          >
            {streak?.currentStreak ?? 0}
          </p>
          <p style={{
            fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink-3)',
            fontFamily: SFT, marginBottom: '16px',
          }}>
            {streak?.currentStreak === 1 ? tr('day in a row') : tr('days in a row')}
          </p>

          {/* Week tracker */}
          <div style={{ display: 'flex', justifyContent: 'space-between', gap: 'clamp(4px, 1.5vw, 8px)' }}>
            {week.map((d, i) => (
              <div key={i} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '8px', flex: 1 }}>
                <span style={{ fontSize: 'var(--text-xs)', fontWeight: 600, color: 'var(--ink-4)', fontFamily: SFT }}>{d.label}</span>
                <div className="streak-dot" style={{
                  width: '34px', height: '34px', borderRadius: '50%',
                  display: 'flex', alignItems: 'center', justifyContent: 'center',
                  background: d.done ? SKY : 'var(--canvas)',
                  border: d.done ? 'none' : d.today ? `2px solid ${SKY}` : '1px solid var(--line-idle)',
                }}>
                  {d.done && (
                    <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="#fff" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round">
                      <polyline points="20 6 9 17 4 12" />
                    </svg>
                  )}
                  {d.today && (
                    <span style={{ width: '9px', height: '9px', borderRadius: '50%', background: SKY }} />
                  )}
                </div>
              </div>
            ))}
          </div>

          {streak?.longestStreak > 0 && (
            <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', fontFamily: SFT, margin: '18px 0 0' }}>
              {streak.longestStreak === 1 ? tr('Best streak: 1 day') : tr('Best streak: {count} days', { count: streak.longestStreak })}
            </p>
          )}
        </>
      )}
    </div>
  );
}
