import { useState } from 'react';
import SegmentedTabs from '../components/SegmentedTabs';
import { Link, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/useAuth';
import NavBar from '../components/NavBar';
import { STEPS } from '../data/guideContent';
import { tr } from '../i18n';

const SFD = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SF = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;
const SKY = 'var(--blue)';

// Simple header shown to logged-out visitors (logged-in users get the NavBar).
function PublicHeader() {
  return (
    <header style={{
      background: 'var(--canvas)', minHeight: '72px', boxSizing: 'border-box', display: 'flex', flexWrap: 'wrap', alignItems: 'center',
      justifyContent: 'space-between', gap: '8px 16px', padding: '10px clamp(16px, 5vw, 32px)', borderBottom: '1px solid var(--border)',
    }}>
      <Link to="/" style={{
        display: 'inline-flex', alignItems: 'center', gap: '8px',
        fontFamily: SFD, fontSize: '24px', fontWeight: 600, color: 'var(--green-deep)',
        letterSpacing: '-0.4px', textDecoration: 'none',
      }}>
        <img src="/logo.png" alt={tr('Towinly logo')} style={{ width: 44, height: 44, objectFit: 'contain' }} />
        {tr('Towinly')}
      </Link>
      <div style={{ display: 'flex', alignItems: 'center', gap: '18px' }}>
        <Link to="/login" style={{ fontFamily: SF, fontSize: '16px', color: 'var(--ink-slate)', textDecoration: 'none' }}>
          {tr('Log in')}
        </Link>
        <Link to="/register" style={{
          fontFamily: SF, fontSize: '16px', fontWeight: 600, color: '#fff', background: SKY,
          padding: '9px 20px', borderRadius: '9999px', textDecoration: 'none',
        }}>
          {tr('Get started')}
        </Link>
      </div>
    </header>
  );
}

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
      {isLoggedIn ? <NavBar /> : <PublicHeader />}

      <div style={{ maxWidth: '760px', margin: '0 auto', padding: '40px 24px 80px' }}>
        <h1 style={{
          fontFamily: 'var(--font-display)', fontSize: 'var(--text-xl)', fontWeight: 400, color: 'var(--ink)',
          letterSpacing: '-0.02em', margin: '0 0 18px',
        }}>
          {tr('How It Works')}
        </h1>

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

        <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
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
