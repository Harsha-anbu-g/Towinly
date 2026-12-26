import { useRef } from 'react';
import { tr } from '../i18n';
import { withTyped } from '../lib/tags';
import Spoken from './Spoken';

const SKY_TINT = 'var(--blue-tint)';
const SKY_BORDER = 'var(--blue-soft)';

// `id` goes on the real text input so a <label htmlFor> can point at it. The word being typed
// belongs to the page (`draft`), so a save or a question before leaving can count it.
export default function TagInput({
  id, value = [], onChange, draft = '', onDraft, placeholder = tr('Type and press Enter…'), style,
}) {
  const inputRef = useRef(null);

  function removeTag(idx) {
    onChange(value.filter((_, i) => i !== idx));
  }

  function handleKeyDown(e) {
    if (e.key === 'Enter') {
      e.preventDefault();
      onChange(withTyped(value, draft));
      onDraft('');
    } else if (e.key === 'Backspace' && draft === '' && value.length > 0) {
      removeTag(value.length - 1);
    }
  }

  return (
    <div
      className="focus-wrap"
      onClick={() => inputRef.current?.focus()}
      style={{
        display: 'flex',
        flexWrap: 'wrap',
        gap: '6px',
        padding: '6px 12px',
        border: '1px solid var(--border)',
        borderRadius: 'var(--radius-md)',
        background: 'var(--surface)',
        cursor: 'text',
        minHeight: '46px',
        alignItems: 'center',
        ...style,
      }}
    >
      {value.map((tag, i) => (
        <span key={i} style={{
          display: 'inline-flex',
          alignItems: 'center',
          gap: '4px',
          background: SKY_TINT,
          border: `1px solid ${SKY_BORDER}`,
          color: 'var(--blue-deep)',
          borderRadius: '9999px',
          padding: '3px 10px 3px 12px',
          fontSize: 'var(--text-sm)',
          fontWeight: 600,
          whiteSpace: 'nowrap',
        }}>
          {tag}
          <button
            type="button"
            onClick={e => { e.stopPropagation(); removeTag(i); }}
            style={{
              background: 'none',
              border: 'none',
              cursor: 'pointer',
              color: 'var(--blue-deep)',
              // 32x32 hit area; negative margins keep the chip visually compact
              width: '32px',
              height: '32px',
              margin: '-8px -10px -8px -4px',
              padding: '0',
              lineHeight: 1,
              fontSize: '16px',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
            }}
          >
            <Spoken words={tr('Remove {tag}', { tag })}>
              ×
            </Spoken>
          </button>
        </span>
      ))}
      <input
        id={id}
        ref={inputRef}
        value={draft}
        maxLength={100}
        onChange={e => onDraft(e.target.value)}
        onKeyDown={handleKeyDown}
        placeholder={value.length === 0 ? placeholder : ''}
        style={{
          border: 'none',
          outline: 'none',
          background: 'transparent',
          fontSize: '16px',
          color: 'var(--ink)',
          minWidth: '120px',
          flex: 1,
          minHeight: '32px',
          padding: 0,
          fontFamily: 'inherit',
        }}
      />
    </div>
  );
}
