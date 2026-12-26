import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import NavBar from '../components/NavBar';
import LoadFailed from '../components/LoadFailed';
import StreakCard from '../components/StreakCard';
import CheckInFamilyNote from '../components/CheckInFamilyNote';
import { getMyStreak, checkInToday } from '../api/streaks';
import { listFamilyLinks } from '../api/family';
import { useToast } from '../context/useToast';
import { tr } from '../i18n';
import { markCheckinSeen } from '../lib/checkinSeen';

const SFT = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;
const SKY = 'var(--blue)';

// The check-in button and the "already done" row swap places in the same slot.
// Holding one height across both stops the page jumping under a tapping thumb.
const ACTION_SLOT_MIN_HEIGHT = '68px';

function greeting() {
  const h = new Date().getHours();
  if (h < 12) return tr('Good morning');
  if (h < 18) return tr('Good afternoon');
  return tr('Good evening');
}

/**
 * The daily check-in. Elder-only (see ElderOnly on the /streaks route): a
 * helper has nobody waiting to hear they are alright, so they have no check-in.
 *
 * The page leads with the reason rather than the score. Tapping "I'm here
 * today" is what puts "All looks well — Margaret checked in today" on her
 * family's own page, and she should be able to see that is what she is doing.
 * The streak sits underneath: the reward, not the reason.
 */
export default function Streaks() {
  const navigate = useNavigate();
  const { toast } = useToast();
  const [streak, setStreak] = useState(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [familyNames, setFamilyNames] = useState([]);
  const [familyKnown, setFamilyKnown] = useState(false);

  const loadStreak = useCallback(() => getMyStreak()
    .then(r => { setStreak(r); setFailed(false); })
    .catch(() => setFailed(true))
    .finally(() => setLoading(false)), []);

  useEffect(() => { markCheckinSeen(); }, []);

  useEffect(() => {
    const onVisible = () => { if (!document.hidden) loadStreak(); };
    onVisible();
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('towinly:changed', onVisible);
    return () => {
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('towinly:changed', onVisible);
    };
  }, [loadStreak]);

  // Who sees this check-in. Only the links where she sits in the elder seat —
  // the family she watches over herself are on the other side and see nothing.
  // A failure here shows no family line at all; the check-in itself must never
  // wait on this call.
  useEffect(() => {
    listFamilyLinks()
      .then(r => {
        setFamilyNames((r?.activeLinks || [])
          .filter(l => l.iAmElder)
          .map(l => l.otherUserName)
          .filter(Boolean));
        setFamilyKnown(true);
      })
      .catch(() => {});
  }, []);

  const [checkingIn, setCheckingIn] = useState(false);
  const [checkedInOn, setCheckedInOn] = useState(null);
  const justCheckedIn = checkedInOn === new Date().toDateString();
  const alreadyDone = streak?.alreadyCheckedIn || justCheckedIn;

  async function handleCheckIn() {
    setCheckingIn(true);
    try {
      // The backend returns 200 with alreadyCheckedIn=true for a same-day repeat,
      // so a real exception here means the check-in genuinely failed.
      const r = await checkInToday();
      setStreak(r);
      setFailed(false);
      setCheckedInOn(new Date().toDateString());
    } catch (err) {
      toast.error(
        err?.response?.data?.message ||
        tr('Could not check in. Please try again.')
      );
    } finally {
      setCheckingIn(false);
    }
  }

  return (
    <div style={{ minHeight: '100svh', display: 'flex', flexDirection: 'column', background: 'var(--surface-pearl)', fontFamily: SFT }}>
      <NavBar />
      <div style={{ flex: 1, display: 'flex' }}>

      {/* The check-in */}
      <div className="streaks-right" style={{
        flex: 1, display: 'flex', flexDirection: 'column',
        alignItems: 'center', justifyContent: 'flex-start',
        background: 'var(--surface-pearl)', padding: '28px 36px',
      }}>
        <div className="streaks-in" style={{ width: '100%', maxWidth: '420px', textAlign: 'center' }}>
        <div className="streaks-ask">

          {/* Greeting */}
          <p className="streaks-greeting" style={{
            fontSize: 'var(--text-base)', color: 'var(--ink-3)', fontFamily: SFT,
            marginBottom: '8px', fontWeight: 500,
          }}>
            {greeting()}
          </p>
          <h1 className="streaks-heading" style={{
            fontFamily: 'var(--font-display)', fontSize: 'clamp(28px, 7vw, 40px)', fontWeight: 400,
            color: 'var(--ink)', letterSpacing: '-0.02em',
            marginBottom: '20px', lineHeight: 1.15,
          }}>
            {alreadyDone
              ? (familyNames.length > 0 ? tr("Your family knows you're alright today.") : tr('You checked in today.'))
              : tr("Let your family know you're alright.")}
          </h1>

          {/* The one thing this page asks for, and who it reaches. */}
          {!loading && (
            <div style={{ marginBottom: '22px' }}>
              {alreadyDone ? (
                <div style={{
                  minHeight: ACTION_SLOT_MIN_HEIGHT,
                  display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '10px',
                  border: '1.5px solid var(--green-line)', borderRadius: '9999px',
                  padding: '14px 20px',
                }}>
                  <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="var(--green-deep)"
                    strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                    <polyline points="20 6 9 17 4 12" />
                  </svg>
                  <span style={{ fontSize: '17px', color: 'var(--green-deep)', fontWeight: 600, fontFamily: SFT }}>
                    {tr('You checked in today')}
                  </span>
                </div>
              ) : (
                <button
                  onClick={handleCheckIn}
                  disabled={checkingIn}
                  style={{
                    width: '100%', minHeight: ACTION_SLOT_MIN_HEIGHT,
                    background: SKY, color: '#fff',
                    border: 'none', borderRadius: '9999px',
                    padding: '20px 0', fontSize: '20px', fontWeight: 600,
                    fontFamily: SFT, cursor: checkingIn ? 'not-allowed' : 'pointer',
                    letterSpacing: '-0.2px',
                    opacity: checkingIn ? 0.7 : 1,
                  }}
                >
                  {checkingIn ? tr('Checking in…') : tr("I'm here today")}
                </button>
              )}
              {familyKnown && <CheckInFamilyNote names={familyNames} checkedIn={alreadyDone} />}
            </div>
          )}

          {/* Where to next: straight under the one question, so leaving
              never means scrolling past the streak. */}
          {!loading && (
            alreadyDone ? (
              <div style={{ display: 'flex', flexDirection: 'column', gap: '12px', marginBottom: '22px' }}>
                <button
                  onClick={() => navigate('/dashboard')}
                  style={{
                    width: '100%', background: SKY, color: '#fff',
                    border: 'none', borderRadius: '9999px',
                    padding: '18px 0', fontSize: '17px', fontWeight: 600,
                    fontFamily: SFT, cursor: 'pointer',
                  }}
                >
                  {tr('Continue to Dashboard')}
                </button>
                <button
                  onClick={() => navigate('/game')}
                  style={{
                    width: '100%', background: 'var(--canvas)', color: 'var(--ink)',
                    border: '1.5px solid var(--border)', borderRadius: '9999px',
                    padding: '16px 0', fontSize: '16px', fontWeight: 600,
                    fontFamily: SFT, cursor: 'pointer',
                  }}
                >
                  {tr('Play the game')}
                </button>
              </div>
            ) : (
              <div style={{ textAlign: 'center', margin: '-12px 0 18px' }}>
                <button
                  onClick={() => navigate('/dashboard')}
                  style={{
                    background: 'none', border: 'none', cursor: 'pointer',
                    fontSize: '16px', color: 'var(--ink-3)', fontFamily: SFT,
                    textDecoration: 'underline', padding: '10px 8px',
                    minHeight: '44px', // elderly-first tap-target floor
                  }}
                >
                  {tr('Skip for now, go to dashboard')}
                </button>
              </div>
            )
          )}

        </div>

          {/* The run of days behind it — the reward, not the reason. */}
          {failed && !streak
            ? <LoadFailed onRetry={loadStreak} />
            : <StreakCard streak={streak} loading={loading} justCheckedIn={justCheckedIn} />}

        </div>
      </div>
      </div>
    </div>
  );
}
