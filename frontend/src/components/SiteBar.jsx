import { Link } from 'react-router-dom';
import { useAuth } from '../context/useAuth';
import NavBar from './NavBar';
import { tr } from '../i18n';

const SFD = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SF = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

export default function SiteBar({ quiet = false }) {
  const { user } = useAuth();
  if (user) return <NavBar />;
  return (
    <header className="page-bar" style={{
      background: 'var(--canvas)', minHeight: '60px', boxSizing: 'border-box', display: 'flex', flexWrap: 'wrap', alignItems: 'center',
      justifyContent: 'space-between', gap: '4px 8px', paddingBlock: '7px', borderBottom: '1px solid var(--border)',
    }}>
      <Link to="/" style={{
        display: 'inline-flex', alignItems: 'center', gap: '8px', minHeight: '44px',
        fontFamily: SFD, fontSize: '21px', fontWeight: 600, color: 'var(--green-deep)',
        letterSpacing: '-0.374px', textDecoration: 'none',
      }}>
        <img src="/logo.png" alt={tr('Towinly logo')} style={{ width: 38, height: 38, objectFit: 'contain' }} />
        {tr('Towinly')}
      </Link>
      <div style={{ display: 'flex', alignItems: 'center', gap: 'clamp(10px, 3vw, 18px)' }}>
        <Link to="/login" style={{ display: 'inline-flex', alignItems: 'center', minHeight: '44px', fontFamily: SF, fontSize: '16px', color: 'var(--ink-slate)', textDecoration: 'none' }}>
          {tr('Log in')}
        </Link>
        <Link to="/register" className={quiet ? 'ghost-btn' : 'primary-btn'} style={{ textDecoration: 'none', paddingInline: 'clamp(16px, 5vw, 20px)' }}>
          {tr('Get started')}
        </Link>
      </div>
    </header>
  );
}
