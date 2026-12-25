import { useState } from 'react';
import SegmentedTabs from '../components/SegmentedTabs';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../context/useAuth';
import SiteBar from '../components/SiteBar';
import { STEPS } from '../data/guideContent';
import { tr } from '../i18n';

export default function Guide() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const isLoggedIn = !!user;

  const [role, setRole] = useState(
    user?.role === 'HELPER' ? 'HELPER' : user?.role === 'FAMILY' ? 'FAMILY' : 'ELDER'
  );

  const ctx = { role, isLoggedIn, navigate };

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <SiteBar />

      <div className="page">
        <h1 className="page-title">{tr('How It Works')}</h1>

        <div style={{ marginBottom: '24px' }}>
          <SegmentedTabs
            label={tr('How It Works')}
            value={role}
            onChange={setRole}
            segments={[
              { id: 'ELDER', label: tr("I'm an Elder") },
              { id: 'HELPER', label: tr("I'm a Helper") },
              { id: 'FAMILY', label: tr("I'm Family") },
            ]}
          />
        </div>

        <div className="guide-list" style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
          {STEPS.map(s => (
            <section key={s.id} id={s.id} style={{
              background: 'var(--canvas)', borderRadius: '18px', border: '1px solid var(--border)',
              padding: '24px 28px',
            }}>
              {s.render(ctx)}
            </section>
          ))}
        </div>
      </div>
    </div>
  );
}
