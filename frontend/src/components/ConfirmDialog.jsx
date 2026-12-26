import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { tr } from '../i18n';

const SFD = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFT = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

function keepFocusInside(event, card) {
  const buttons = [...(card?.querySelectorAll('button:not([disabled])') ?? [])];
  if (!buttons.length) return;
  const at = buttons.indexOf(document.activeElement);
  const next = event.shiftKey ? at - 1 : at + 1;
  if (at >= 0 && next >= 0 && next < buttons.length) return;
  event.preventDefault();
  buttons.at(event.shiftKey ? -1 : 0).focus();
}

/**
 * One shared confirmation dialog for the whole app.
 *
 * Covers several usability heuristics in one place:
 *  - Error prevention (H5): confirm before a consequential action.
 *  - User control & freedom (H3): Cancel button, backdrop click, and Esc all back out.
 *  - Consistency & standards (H4): every confirm in Towinly looks and behaves the same.
 *  - Flexibility & efficiency (H7): Esc cancels; Enter presses the button in focus.
 *
 * Controlled component — render it with `open` and handle `onConfirm` / `onCancel`.
 * While a promise from `onConfirm` is running, both buttons wait.
 */
export default function ConfirmDialog({ open, ...rest }) {
  return open ? <Question {...rest} /> : null;
}

function Question({
  title,
  message,
  confirmLabel = tr('Confirm'),
  cancelLabel = tr('Cancel'),
  danger = false,
  loading: saving = false,
  onConfirm,
  onCancel,
}) {
  const cardRef = useRef(null);
  const cancelRef = useRef(null);
  const confirmRef = useRef(null);
  const [working, setWorking] = useState(false);
  const loading = saving || working;

  async function confirm() {
    if (loading) return;
    const running = onConfirm?.();
    if (!running?.then) return;
    setWorking(true);
    try { await running; } finally { setWorking(false); }
  }

  useEffect(() => {
    const cameFrom = document.activeElement;
    (danger ? cancelRef : confirmRef).current?.focus();
    return () => cameFrom?.focus?.();
  }, []); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    const onKey = (e) => {
      if (e.key === 'Escape') { e.preventDefault(); if (!loading) onCancel?.(); }
      if (e.key === 'Tab') keepFocusInside(e, cardRef.current);
    };
    window.addEventListener('keydown', onKey);
    // Lock background scroll while the dialog is up.
    const prev = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      window.removeEventListener('keydown', onKey);
      document.body.style.overflow = prev;
    };
  }, [loading, onCancel]);

  const accent = danger ? 'var(--red-deep)' : 'var(--blue)';

  return createPortal(
    <div
      onClick={() => { if (!loading) onCancel?.(); }}
      role="presentation"
      style={{
        position: 'fixed', inset: 0, zIndex: 'var(--z-modal)',
        background: 'rgba(20,55,80,0.45)',
        display: 'flex', alignItems: 'center', justifyContent: 'center',
        padding: '24px',
        animation: 'confirmFade 0.15s ease',
      }}
    >
      <div
        ref={cardRef}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby="confirm-title"
        aria-describedby={message ? 'confirm-message' : undefined}
        style={{
          background: 'var(--canvas)', borderRadius: '18px',
          maxWidth: '380px', width: '100%',
          border: '1px solid var(--border)',
          fontFamily: SFT, overflow: 'hidden',
          animation: 'confirmPop 0.18s cubic-bezier(0,0,0.2,1)',
        }}
      >
        <div style={{ padding: '26px 26px 20px' }}>
          <h3 id="confirm-title" style={{
            margin: '0 0 8px', fontSize: '20px', fontWeight: 600,
            color: 'var(--ink)', fontFamily: SFD, letterSpacing: '-0.3px',
          }}>
            {title}
          </h3>
          {message && (
            <p id="confirm-message" style={{ margin: 0, fontSize: '16px', color: 'var(--ink-slate-2)', lineHeight: 1.5 }}>
              {message}
            </p>
          )}
        </div>
        <div style={{
          display: 'flex', flexWrap: 'wrap', gap: '10px',
          padding: '0 26px 24px',
        }}>
          <button
            ref={cancelRef}
            onClick={() => { if (!loading) onCancel?.(); }}
            aria-disabled={loading}
            style={{
              flex: '1 1 auto', minHeight: '44px', padding: '8px 16px',
              background: 'var(--canvas)', color: 'var(--ink-slate)',
              border: '1.5px solid var(--hairline-2)', borderRadius: '9999px',
              fontSize: '16px', fontWeight: 600, fontFamily: SFT,
              cursor: loading ? 'not-allowed' : 'pointer',
            }}
          >
            {cancelLabel}
          </button>
          <button
            ref={confirmRef}
            onClick={confirm}
            aria-disabled={loading}
            style={{
              flex: '1 1 auto', minHeight: '44px', padding: '8px 16px',
              background: accent, color: '#ffffff',
              border: 'none', borderRadius: '9999px',
              fontSize: '16px', fontWeight: 600, fontFamily: SFT,
              cursor: loading ? 'not-allowed' : 'pointer',
              opacity: loading ? 0.7 : 1,
            }}
          >
            {loading ? tr('Working…') : confirmLabel}
          </button>
        </div>
      </div>
      <style>{`
        @keyframes confirmFade { from { opacity: 0 } to { opacity: 1 } }
        @keyframes confirmPop  { from { opacity: 0; transform: scale(0.96) translateY(8px) } to { opacity: 1; transform: none } }
      `}</style>
    </div>,
    document.body,
  );
}
