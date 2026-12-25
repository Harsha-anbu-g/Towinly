import { tr } from '../i18n';

export default function NoteCard({ children }) {
  return (
    <main className="note-page">
      <div className="note-card">
        <img src="/tortoise-logo-alpha.png" alt={tr('Towinly')} width="48" height="48" />
        {children}
      </div>
    </main>
  );
}
