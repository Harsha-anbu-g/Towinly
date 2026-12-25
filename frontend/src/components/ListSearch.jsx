import SmoothInput from './SmoothInput';
import { tr } from '../i18n';

/** The search box above a list of people or requests. */
export default function ListSearch({ value, onChange }) {
  return (
    <div className="list-search" style={{ position: 'relative' }}>
      <svg aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="var(--ink-4)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"
        style={{ position: 'absolute', left: '16px', top: '50%', transform: 'translateY(-50%)', pointerEvents: 'none' }}>
        <circle cx="11" cy="11" r="8" /><line x1="21" y1="21" x2="16.65" y2="16.65" />
      </svg>
      <SmoothInput
        type="search"
        className="field"
        value={value}
        onChange={e => onChange(e.target.value)}
        placeholder={tr('Search')}
        aria-label={tr('Search')}
        style={{
          width: '100%', boxSizing: 'border-box', height: '48px', borderRadius: '9999px',
          padding: '0 18px 0 44px', fontSize: '16px', background: 'var(--canvas)',
        }}
      />
    </div>
  );
}

/** What a list says when nothing in it matches the search. */
export function SearchMiss({ query }) {
  return (
    <p role="status" style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.5, margin: 0, padding: '16px 0', overflowWrap: 'anywhere' }}>
      {tr('No matches for “{trim}”.', { trim: query.trim() })}
    </p>
  );
}
