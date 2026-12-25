import { tr } from '../i18n';

/** Says a load failed, so it is never mistaken for "nothing here", and offers another try. */
export default function LoadFailed({ onRetry, style }) {
  return (
    <div className="empty" style={{
      background: 'var(--canvas)', border: '1px solid var(--border)', borderRadius: '18px',
      padding: '24px', marginBottom: '14px', textAlign: 'center', ...style,
    }}>
      <p role="alert" style={{ fontSize: '16px', color: 'var(--ink)', lineHeight: 1.5, margin: '0 0 12px' }}>
        {tr("We couldn't load this right now. Please check your connection and try again.")}
      </p>
      <button type="button" onClick={onRetry} className="ghost-btn" style={{ minHeight: '44px' }}>
        {tr('Try again')}
      </button>
    </div>
  );
}
