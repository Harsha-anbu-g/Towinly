import { useId, useState } from 'react';
import { ChevronDown, Users } from 'lucide-react';

export default function FamilyFold({ title, children }) {
  const [open, setOpen] = useState(false);
  const bodyId = useId();
  return (
    <div className="fold">
      <button type="button" className="fold-btn" aria-expanded={open} aria-controls={bodyId} onClick={() => setOpen(o => !o)}>
        <Users size={16} strokeWidth={2} aria-hidden="true" />{title}
        <ChevronDown className="fold-arrow" size={20} strokeWidth={2} aria-hidden="true" />
      </button>
      <div id={bodyId} className="fold-body" hidden={!open}>{children}</div>
    </div>
  );
}
