import { useEffect, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { setLeaveGuard } from './leaveQuestion';

const opensHere = (event, link) => event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey
  && !event.altKey && (!link.target || link.target === '_self') && !link.hasAttribute('download')
  && link.origin === window.location.origin;

/**
 * Asks before a page with half-written words is left by a link, the browser's
 * Back button, a reload or a closed tab, or cleared by a new language or a log-out.
 * @param {() => boolean} isWriting whether there is something to lose right now
 * @param {(leave: () => void) => void} ask show the question; call leave() if they agree
 * @param {boolean} [keptHere] the words stay while the address keeps the same path, as on a page with tabs
 */
export function useLeaveGuard(isWriting, ask, keptHere = false) {
  const navigate = useNavigate();
  const latest = useRef({ isWriting, ask, navigate });
  useEffect(() => { latest.current = { isWriting, ask, navigate }; });

  useEffect(() => {
    let here = { state: window.history.state, url: window.location.href };
    let leaving = false;
    const remember = () => { here = { state: window.history.state, url: window.location.href }; };

    const onClick = (event) => {
      const link = event.target.closest?.('a[href]');
      if (!link || !opensHere(event, link) || !latest.current.isWriting()) return;
      if (link.pathname === window.location.pathname && (keptHere || link.search === window.location.search)) return;
      event.preventDefault();
      event.stopPropagation();
      const to = link.pathname + link.search + link.hash;
      latest.current.ask(() => latest.current.navigate(to));
    };
    const onBack = (event) => {
      if (leaving) { leaving = false; return; }
      if (!latest.current.isWriting()) return;
      if (keptHere && window.location.pathname === new URL(here.url).pathname) return;
      event.stopImmediatePropagation();
      window.history.pushState(here.state, '', here.url);
      latest.current.ask(() => { leaving = true; window.history.back(); });
    };
    const onClose = (event) => { if (latest.current.isWriting()) event.preventDefault(); };

    document.addEventListener('click', onClick, true);
    document.addEventListener('input', remember, true);
    window.addEventListener('beforeunload', onClose);
    const release = setLeaveGuard({
      isWriting: () => latest.current.isWriting(),
      ask: (go) => latest.current.ask(go),
      onBack,
    });
    return () => {
      document.removeEventListener('click', onClick, true);
      document.removeEventListener('input', remember, true);
      release();
      window.removeEventListener('beforeunload', onClose);
    };
  }, [keptHere]);
}
