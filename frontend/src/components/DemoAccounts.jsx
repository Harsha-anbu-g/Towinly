import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { logInWithPassword } from '../api/auth';
import { useAuth } from '../context/useAuth';
import { landingPathForRole } from '../lib/landingPath';
import { tr } from '../i18n';

const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

const DEMO = {
  ELDER:  { identifier: 'elder',  password: '12345678' },
  HELPER: { identifier: 'helper', password: '123456789' },
  FAMILY: { identifier: 'demo.sarah@towin.app', password: 'DemoSarah!2026' },
};

/* The site's one demo quick-way-in, shown on the log-in page. The create-account
   page links here instead of repeating it. */
export default function DemoAccounts() {
  const navigate = useNavigate();
  const { login } = useAuth();
  const [guestLoading, setGuestLoading] = useState('');
  const [error, setError] = useState('');

  const handleGuest = async (role) => {
    setGuestLoading(role);
    setError('');
    try {
      const data = await logInWithPassword(DEMO[role]);
      login(data.token);
      navigate(landingPathForRole(data.role), { replace: true });
    } catch (err) {
      setError(
        err?.response?.status === 429
          ? (err.response.data?.message || tr('Too many attempts. Please try again later.'))
          : tr('Could not start demo session. Please try again.')
      );
    } finally {
      setGuestLoading('');
    }
  };

  return (
    <div style={{
      marginBottom: '20px', background: 'var(--blue-wash)',
      border: '1.5px solid var(--blue)', borderRadius: '16px',
      padding: '18px 16px 14px', position: 'relative', fontFamily: SFText,
    }}>
      {/* The old highlight: a blue box with a "Demo" tab on its top edge */}
      <span style={{
        position: 'absolute', top: '-11px', left: '50%', transform: 'translateX(-50%)',
        background: 'var(--action-fill)', color: 'var(--action-ink)',
        fontSize: '13px', fontWeight: 600,
        padding: '3px 12px', borderRadius: '9999px',
      }}>
        {tr('Demo')}
      </span>
      <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', textAlign: 'center', margin: '0 0 10px' }}>
        {tr('Just want to see how it works?')}
      </p>
      <div style={{ display: 'flex', gap: '8px' }}>
        {[
          { role: 'ELDER', label: tr('Elder'), name: tr('Try as an Elder') },
          { role: 'HELPER', label: tr('Helper'), name: tr('Try as a Helper') },
          { role: 'FAMILY', label: tr('Family'), name: tr('Try as Family') },
        ].map(({ role, label, name }) => (
          <button
            key={role}
            type="button"
            onClick={() => handleGuest(role)}
            disabled={!!guestLoading}
            aria-label={name}
            style={{
              flex: 1, minHeight: '40px', padding: '0 8px',
              background: 'var(--canvas)', border: '1.5px solid var(--blue-soft)',
              borderRadius: '9999px',
              fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--blue-deep)',
              cursor: guestLoading ? 'not-allowed' : 'pointer',
              opacity: guestLoading && guestLoading !== role ? 0.5 : 1,
              transition: 'border-color 0.15s ease-out',
              fontFamily: SFText,
            }}
            onMouseEnter={e => { if (!guestLoading) e.currentTarget.style.borderColor = 'var(--blue)'; }}
            onMouseLeave={e => { e.currentTarget.style.borderColor = 'var(--blue-soft)'; }}
          >
            {guestLoading === role ? tr('Opening…') : label}
          </button>
        ))}
      </div>
      {error && (
        <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--red-error)', textAlign: 'center', margin: '10px 0 0' }}>
          {error}
        </p>
      )}
    </div>
  );
}
