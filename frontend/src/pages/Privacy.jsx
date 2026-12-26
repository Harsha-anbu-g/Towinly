import { useGoBack } from '../lib/useGoBack';
import { privacySections } from '../lib/legalCopy';
import { legalContactEmail } from '../lib/legalContact';
import LegalDraftNotice from '../components/LegalDraftNotice';
import LegalSections from '../components/LegalSections';
import SiteBar from '../components/SiteBar';

export default function Privacy() {
  const goBack = useGoBack('/');
  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <SiteBar />
      <main className="page" style={{ color: 'var(--ink-deep)', lineHeight: 1.7 }}>
        <button type="button" className="page-back" onClick={goBack}>Back</button>
        <h1 className="page-title">Privacy Policy</h1>

        <LegalDraftNotice />

        <div className="cols"><LegalSections sections={privacySections(legalContactEmail())} /></div>
      </main>
    </div>
  );
}
