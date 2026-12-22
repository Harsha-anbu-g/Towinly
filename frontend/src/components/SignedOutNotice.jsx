import { useEffect, useState } from 'react';
import { useLocation } from 'react-router-dom';
import { SIGNED_OUT_EVENT } from '../lib/session';
import { tr } from '../i18n';

const LOGGED_OUT_PAGES = ['/', '/login', '/register'];

/** Says the session ended while the page stays open, so half-written words can be copied first. */
export default function SignedOutNotice() {
  const { pathname } = useLocation();
  const [shown, setShown] = useState(false);

  useEffect(() => {
    const show = () => setShown(true);
    window.addEventListener(SIGNED_OUT_EVENT, show);
    return () => window.removeEventListener(SIGNED_OUT_EVENT, show);
  }, []);

  if (!shown || LOGGED_OUT_PAGES.includes(pathname)) return null;
  return (
    <div role="alert" className="signed-out-notice">
      <span>{tr('You have been logged out. Copy what you wrote, then log in again.')}</span>
      <button type="button" className="btn-primary" onClick={() => window.location.assign('/login')}>
        {tr('Log in')}
      </button>
    </div>
  );
}
