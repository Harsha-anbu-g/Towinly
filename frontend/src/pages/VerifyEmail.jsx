import { useCallback, useEffect, useRef, useState } from 'react';
import { useSearchParams, Link } from 'react-router-dom';
import { verifyEmail } from '../api/auth';
import GoToLogIn from '../components/GoToLogIn';
import NoteCard from '../components/NoteCard';
import { tr } from '../i18n';

// Landing page for the link sent in the verification email. Reads ?token=,
// confirms it with the backend, and shows the result. No auth required.
export default function VerifyEmail() {
  const [params] = useSearchParams();
  // A missing token is known at mount — derive the initial state instead of
  // setting state synchronously inside the effect.
  const [state, setState] = useState(() => params.get('token') ? 'verifying' : 'error'); // verifying | success | error | unreachable
  const ran = useRef(false);

  const check = useCallback(() => {
    verifyEmail({ token: params.get('token') })
      .then(() => setState('success'))
      .catch((err) => setState(err?.response?.status === 400 ? 'error' : 'unreachable'));
  }, [params]);

  useEffect(() => {
    if (ran.current) return; // guard against React 18 double-invoke in dev
    ran.current = true;
    if (params.get('token')) check(); // without one, error is already derived above
  }, [params, check]);

  const linkStyle = { color: 'var(--blue-deep)', fontWeight: 600, textDecoration: 'none' };

  return (
    <NoteCard>
      {state === 'verifying' && (
        <>
          <h1 className="page-title">{tr('Verifying your email…')}</h1>
          <p style={{ color: 'var(--slate)' }}>{tr('Just a moment.')}</p>
        </>
      )}
      {state === 'success' && (
        <>
          <h1 className="page-title">{tr('Email verified')}</h1>
          <p style={{ color: 'var(--slate)', marginBottom: 24 }}>
            {tr('Your account is ready. Please log in to get started.')}
          </p>
          <GoToLogIn style={linkStyle} />
        </>
      )}
      {state === 'error' && (
        <>
          <h1 className="page-title">{tr("Link didn't work")}</h1>
          <p style={{ color: 'var(--slate)', marginBottom: 24 }}>
            {tr('This link is invalid, has expired, or was already used. If you confirmed your email before, just log in. If not, please sign up again to get a fresh one.')}
          </p>
          <GoToLogIn style={linkStyle} />
          <p style={{ marginTop: 16 }}><Link to="/register" style={linkStyle}>{tr('Back to sign up →')}</Link></p>
        </>
      )}
      {state === 'unreachable' && (
        <>
          <h1 style={{ fontSize: 24, fontWeight: 400, marginBottom: 12 }}>{tr('Could not reach Towinly')}</h1>
          <p role="alert" style={{ color: 'var(--slate)', marginBottom: 24 }}>
            {tr('We could not check your link just now. Your link may still be good.')}
          </p>
          <button type="button" onClick={() => { setState('verifying'); check(); }} className="ghost-btn" style={{ minHeight: '44px' }}>{tr('Try again')}</button>
        </>
      )}
    </NoteCard>
  );
}
