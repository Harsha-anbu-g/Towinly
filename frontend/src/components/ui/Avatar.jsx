import { useState } from 'react';
import { toInitials } from '../../lib/initials';

export default function Avatar({ name, photoUrl, size = 48, borderRadius = '50%', className }) {
  const [imgFailed, setImgFailed] = useState(false);
  const base = { width: size, height: size, borderRadius, flexShrink: 0 };

  if (photoUrl && !imgFailed) {
    return (
      <img
        src={photoUrl}
        alt=""
        className={className}
        // Tinted while the photo streams in (S3 presigned URLs can be slow) —
        // an avatar should never flash as an empty white circle.
        style={{ ...base, objectFit: 'cover', background: 'var(--slate-tint)' }}
        onError={() => setImgFailed(true)}
      />
    );
  }

  return (
    <div className={className} style={{
      ...base,
      background: 'var(--slate-tint)',
      display: 'flex', alignItems: 'center', justifyContent: 'center',
      fontSize: Math.max(13, Math.round(size * 0.35)), fontWeight: 600, color: 'var(--ink-slate)',
    }}>
      {toInitials(name)}
    </div>
  );
}
