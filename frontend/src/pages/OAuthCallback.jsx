import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { useAuth } from '../context/useAuth';
import { exchangeSignInCode } from '../api/auth';
import { landingPathForRole } from '../lib/landingPath';
import { clearGoogleStart, startedGoogleHere } from '../lib/session';
import { tr } from '../i18n';

const refusalWords = (code) => {
  if (code === 'account_suspended') return tr('This account is suspended. Please write to help@towinly.com.');
  if (code === 'email_not_verified') return tr('Google has not confirmed that email address yet. Please confirm it with Google, then try again.');
  return tr('Could not connect with Google. Please try again.');
};

export default function OAuthCallback() {
  const [searchParams] = useSearchParams();
  const { login } = useAuth();
  const navigate = useNavigate();
  const [startedHere] = useState(startedGoogleHere);
  // A missing code / provider error is known at mount — derive it as the
  // initial state instead of setting state synchronously inside the effect.
  const [error, setError] = useState(() =>
    (searchParams.get('error') || !searchParams.get('code') || !startedHere)
      ? refusalWords(searchParams.get('error'))
      : ''
  );

  useEffect(() => {
    const code = searchParams.get('code');
    clearGoogleStart();
    if (searchParams.get('error') || !code || !startedHere) return; // error already derived above

    exchangeSignInCode({ code })
      .then(data => {
        if (data.status === 'READY') {
          login(data.token);
          const role = JSON.parse(atob(data.token.split('.')[1])).role;
          navigate(landingPathForRole(role), { replace: true });
        } else if (data.status === 'NEEDS_ONBOARDING') {
          navigate('/auth/setup', {
            replace: true,
            state: {
              onboardingToken: data.onboardingToken,
              email: data.email,
              name: data.name,
            },
          });
        }
      })
      .catch((err) => {
        setError(err?.response?.data?.message || tr('Something went wrong. Please try again.'));
      });
  }, []); // eslint-disable-line react-hooks/exhaustive-deps

  const SF = '-apple-system, "SF Pro Text", system-ui, sans-serif';

  return (
    <div style={{
      display: 'flex', flexDirection: 'column', alignItems: 'center',
      justifyContent: 'center', height: '100%', padding: '40px 24px',
      fontFamily: SF,
    }}>
      {error ? (
        <div style={{ textAlign: 'center', maxWidth: '380px' }}>
          <div role="alert" style={{
            background: 'var(--red-tint)', border: '1px solid var(--red-line)',
            borderRadius: '14px', padding: '20px 24px',
            fontSize: '16px', color: 'var(--red-error)', marginBottom: '20px',
          }}>
            {error}
          </div>
          <button
            onClick={() => navigate('/login', { replace: true })}
            style={{
              height: '44px', padding: '0 28px',
              background: 'var(--action-fill)', color: 'var(--action-ink)',
              border: 'none', borderRadius: '9999px',
              fontSize: '16px', cursor: 'pointer', fontFamily: SF,
            }}
          >
            {tr('Back to log in')}
          </button>
        </div>
      ) : (
        <div style={{ textAlign: 'center', color: 'var(--ink-slate)' }}>
          <div style={{
            width: '40px', height: '40px', borderRadius: '50%',
            border: '3px solid var(--blue-soft)', borderTopColor: 'var(--blue)',
            animation: 'spin 0.8s linear infinite', margin: '0 auto 16px',
          }} />
          <style>{`@keyframes spin { to { transform: rotate(360deg); } }`}</style>
          <p style={{ fontSize: '16px', margin: 0 }}>{tr('One moment…')}</p>
        </div>
      )}
    </div>
  );
}
