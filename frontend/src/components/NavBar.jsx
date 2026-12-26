import { useState, useEffect, useRef } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { Home, Bell, MessageCircle, User, Users, CalendarHeart, HelpCircle, Gamepad2, LogOut, Siren, Plus, Moon, HeartHandshake, ScrollText, Pencil } from 'lucide-react';
import TrustShell from './TrustShell';
import { useAuth } from '../context/useAuth';
import { useTheme } from '../context/useTheme';
import ConfirmDialog from './ConfirmDialog';
import { listFamilyLinks } from '../api/family';
import { getUnreadMessageCount } from '../api/messages';
import { pollVisible } from '../lib/pollVisible';
import { loadNotifications, useNotifications } from '../lib/useNotifications';
import { useSos } from '../context/useSos';
import { askBeforeLeaving } from '../lib/leaveQuestion';
import { tr } from '../i18n';
import LanguagePicker from './LanguagePicker';
import SideMenu from './SideMenu';

const SF = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;
const SFD = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;

// Visual half of the night-mode switch. The row button carries the
// role="switch" semantics; this is decoration only.
function SwitchTrack({ on }) {
  return (
    <span aria-hidden="true" style={{
      display: 'inline-flex', alignItems: 'center', flexShrink: 0,
      width: 40, height: 24, padding: 3, borderRadius: 9999,
      background: on ? 'var(--blue)' : 'var(--slate-soft)',
      transition: 'background 160ms cubic-bezier(0.23, 1, 0.32, 1)',
    }}>
      <span style={{
        width: 18, height: 18, borderRadius: '50%', background: 'var(--canvas)',
        transform: on ? 'translateX(16px)' : 'translateX(0)',
        transition: 'transform 160ms cubic-bezier(0.23, 1, 0.32, 1)',
      }} />
    </span>
  );
}

function MenuLink({ to, label, icon: Icon, pathname, onNavigate }) {
  const active = pathname === to || pathname.startsWith(to + '/');
  return (
    <Link to={to} onClick={onNavigate} style={{
      display: 'flex', alignItems: 'center', justifyContent: 'space-between',
      padding: '16px 0',
      borderBottom: '1px solid var(--hairline)',
      fontSize: '17px', fontFamily: SF,
      fontWeight: active ? 700 : 500,
      color: active ? 'var(--trust-gold)' : 'var(--ink)',
      textDecoration: 'none',
    }}>
      <span style={{ display: 'inline-flex', alignItems: 'center', gap: '14px' }}>
        {Icon && <Icon size={22} strokeWidth={active ? 2.4 : 2} aria-hidden="true" />}
        {label}
      </span>
      {active && <span style={{ width: 6, height: 6, borderRadius: '50%', background: 'var(--trust-gold)' }} />}
    </Link>
  );
}

function CountBadge({ count }) {
  if (!(count > 0)) return null;
  return (
    <span aria-hidden="true" style={{
      position: 'absolute', top: '2px', right: '0px',
      background: 'var(--badge-red)', color: 'var(--canvas)', fontSize: '13px',
      fontWeight: 600, fontFamily: SF, borderRadius: '9999px',
      padding: '1px 5px', minWidth: '16px', textAlign: 'center',
      lineHeight: 1.5, pointerEvents: 'none',
    }}>{count > 99 ? '99+' : count}</span>
  );
}

const DrawerGap = () => <div aria-hidden="true" style={{ height: '16px' }} />;

function AccountLink({ to, label, icon: Icon, onNavigate }) {
  return (
    <Link to={to} role="menuitem" onClick={onNavigate} style={{
      display: 'flex', alignItems: 'center', gap: '10px', minHeight: '44px',
      padding: '10px 12px', borderRadius: '10px', textDecoration: 'none',
      color: 'var(--ink)', fontSize: '16px', fontWeight: 500, fontFamily: SF,
    }}
      onMouseEnter={e => { e.currentTarget.style.background = 'var(--surface)'; }}
      onMouseLeave={e => { e.currentTarget.style.background = 'transparent'; }}
    >
      <Icon size={18} strokeWidth={2} aria-hidden="true" />{label}
    </Link>
  );
}

export default function NavBar({ tabs = null, refreshKey = 0 }) {
  const { user, logout } = useAuth();
  const { theme, toggleTheme } = useTheme();
  const nightOn = theme === 'dark';
  const { pathname } = useLocation();
  const { countdown: sosCountdown, press: pressSos, sending, sent: sosSent } = useSos();
  const cancelSosLabel = sosCountdown === 1
    ? tr('Cancel SOS: it sends in 1 second')
    : tr('Cancel SOS: it sends in {sosCountdown} seconds', { sosCountdown });
  const sosLabel = sosCountdown != null ? cancelSosLabel : tr('Send SOS alert to your emergency contacts');
  const [menuOpen, setMenuOpen] = useState(false);
  const [accountOpen, setAccountOpen] = useState(false);
  const [confirmSignOut, setConfirmSignOut] = useState(false);
  // The beta banner sits above the nav, so the nav isn't always at viewport
  // top — measure its real bottom edge to anchor the mobile drawer below it.
  const navRef = useRef(null);
  const accountRef = useRef(null);
  const drawerRef = useRef(null);
  const menuButtonRef = useRef(null);
  const accountButtonRef = useRef(null);
  const [drawerTop, setDrawerTop] = useState(60);
  // Collapse to the hamburger drawer below 1024px — the desktop rail
  // (logo + core links + Trust pill + SOS + account) needs ~1000px to fit.
  const [isMobile, setIsMobile] = useState(window.innerWidth <= 1024);

  const isElder = user?.role === 'ELDER' || user?.role === 'BOTH';
  const isFamilyRole = user?.role === 'FAMILY';
  const [unread, setUnread] = useState(0);
  const { newCount } = useNotifications(user);
  // Non-FAMILY users who are someone's linked family also get the Family
  // Home entry (US-012) — checked once per mount.
  const [hasFamilySideLink, setHasFamilySideLink] = useState(false);
  const showFamilyHome = isFamilyRole || hasFamilySideLink;

  useEffect(() => {
    const onResize = () => setIsMobile(window.innerWidth <= 1024);
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  const [menuPath, setMenuPath] = useState(pathname);
  if (menuPath !== pathname) {
    setMenuPath(pathname);
    setMenuOpen(false);
    setAccountOpen(false);
  }

  // Close the account dropdown on outside click or Esc
  useEffect(() => {
    if (!accountOpen) return;
    const onClick = (e) => { if (accountRef.current && !accountRef.current.contains(e.target)) setAccountOpen(false); };
    const onKey = (e) => {
      if (e.key !== 'Escape') return;
      setAccountOpen(false);
      accountButtonRef.current?.focus();
    };
    document.addEventListener('mousedown', onClick);
    window.addEventListener('keydown', onKey);
    return () => { document.removeEventListener('mousedown', onClick); window.removeEventListener('keydown', onKey); };
  }, [accountOpen]);

  // Esc closes the open mobile drawer — user control & freedom (H3/H7)
  useEffect(() => {
    if (!menuOpen) return;
    drawerRef.current?.querySelector('a, button')?.focus({ preventScroll: true });
    const onKey = (e) => {
      if (e.key !== 'Escape') return;
      setMenuOpen(false);
      menuButtonRef.current?.focus();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [menuOpen]);

  // Anchor the drawer to the nav's actual bottom (banner may sit above it).
  useEffect(() => {
    if (!menuOpen) return;
    const measure = () => {
      if (navRef.current) setDrawerTop(Math.round(navRef.current.getBoundingClientRect().bottom));
    };
    measure();
    window.addEventListener('resize', measure);
    return () => window.removeEventListener('resize', measure);
  }, [menuOpen]);

  useEffect(() => {
    if (!user || isFamilyRole) return;
    listFamilyLinks()
      .then(r => setHasFamilySideLink([...(r?.activeLinks || []), ...(r?.incomingRequests || [])].some(l => !l.iAmElder)))
      .catch(() => {});
  }, [user, isFamilyRole]);

  useEffect(() => {
    if (!user) return;
    return pollVisible(async signal => {
      try {
        const count = await getUnreadMessageCount(signal);
        if (!signal.aborted) setUnread(count);
      } catch { /* Keep the last known count until the next successful read. */ }
    }, 30000);
  }, [user, refreshKey]);

  useEffect(() => {
    if (!user) return;
    return pollVisible(() => loadNotifications(user), 60000);
  }, [user]);

  const drawerRow = { pathname, onNavigate: () => setMenuOpen(false) };
  const closeAccount = () => setAccountOpen(false);

  const trustActive = pathname === '/trust';
  const tabsInSide = !isMobile && (isFamilyRole || pathname !== '/family-home');
  const tabsInPage = tabsInSide ? null : tabs;

  const iconLinkStyle = (active, color) => ({
    position: 'relative', textDecoration: 'none',
    display: 'flex', alignItems: 'center', justifyContent: 'center',
    width: '44px', height: '44px', borderRadius: '50%',
    color, background: active ? 'var(--surface)' : 'transparent',
  });

  const messagesIcon = (
    <Link
      to="/messages"
      aria-label={unread > 0 ? tr('Messages, {unread} unread', { unread }) : tr('Messages')}
      title={tr('Messages')}
      style={iconLinkStyle(pathname.startsWith('/messages'), 'var(--ink)')}
    >
      <MessageCircle size={24} strokeWidth={2} aria-hidden="true" />
      <CountBadge count={unread} />
    </Link>
  );

  const bellIcon = (
    <Link
      to="/notifications"
      aria-label={newCount > 0 ? tr('Notifications, {newCount} new', { newCount }) : tr('Notifications')}
      title={tr('Notifications')}
      style={iconLinkStyle(pathname === '/notifications', 'var(--ink)')}
    >
      <Bell size={24} strokeWidth={2} aria-hidden="true" />
      <CountBadge count={newCount} />
    </Link>
  );

  const trustIcon = !isFamilyRole && (
    <Link
      to="/trust"
      className="nav-trust"
      aria-label={tr('Trust Score')}
      title={tr('Trust Score')}
      style={iconLinkStyle(trustActive, 'var(--trust-gold)')}
    >
      <TrustShell size={24} strokeWidth={2} aria-hidden="true" />
    </Link>
  );

  return (
    <>
      <nav ref={navRef} className="page-bar" style={{
        background: 'var(--canvas)',
        height: '60px',
        display: 'flex',
        alignItems: 'center',
        position: 'sticky',
        top: 0,
        zIndex: 'var(--z-nav)',
        borderBottom: tabsInPage && isMobile ? 'none' : '1px solid var(--border)',
      }}>
        {/* Brand */}
        <Link to="/dashboard" style={{
          fontSize: '21px', fontWeight: 600, fontFamily: SFD,
          letterSpacing: '-0.374px', color: 'var(--green-deep)',
          textDecoration: 'none', flexShrink: 0,
          display: 'inline-flex', alignItems: 'center', gap: '8px',
          minHeight: '44px', minWidth: '44px', // elderly-first tap-target floor
          marginRight: isMobile ? 0 : '32px',
        }}>
          <img src="/logo.png" alt={tr('Towinly logo')} style={{ width: 38, height: 38, objectFit: 'contain' }} />
          {!isMobile && tr('Towinly')}
        </Link>

        {!isMobile && <div style={{ flex: 1 }} />}

        {/* Desktop right actions */}
        {!isMobile && (
          <div style={{ display: 'flex', alignItems: 'center', gap: '16px' }}>
            {messagesIcon}
            {bellIcon}
            {trustIcon}
            {isElder && (
              <button className="sos-btn" onClick={pressSos} disabled={sending}
                title={sosCountdown != null
                  ? tr('Tap again to cancel before it sends')
                  : tr('Send an urgent alert to all your emergency contacts')}
                aria-label={sosLabel}
                style={{
                fontSize: '16px', fontWeight: 600, fontFamily: SF,
                padding: '10px 22px', minHeight: '44px', borderRadius: '9999px',
                border: `1.5px solid ${sosSent ? 'var(--blue)' : 'var(--danger-ink)'}`,
                cursor: sending ? 'not-allowed' : 'pointer',
                background: 'transparent',
                color: sosSent ? 'var(--blue-deep)' : 'var(--danger-ink)', opacity: sending ? 0.7 : 1,
              }}>{sosCountdown != null ? tr('Sending in {sosCountdown}, tap to cancel', { sosCountdown })
                  : sosSent ? tr('Help sent') : sending ? tr('Sending…') : tr('SOS')}</button>
            )}

            {/* Account circle — Profile & Log out live here */}
            <div ref={accountRef} style={{ position: 'relative' }}>
              <button ref={accountButtonRef} onClick={() => setAccountOpen(o => !o)}
                aria-label={tr('Account menu')} aria-haspopup="true" aria-expanded={accountOpen}
                style={{
                  width: '44px', height: '44px', borderRadius: '50%', border: 'none',
                  cursor: 'pointer', background: 'var(--avatar-grey)', color: 'var(--ink-slate)',
                  fontSize: '16px', fontWeight: 600, fontFamily: SF,
                  display: 'flex', alignItems: 'center', justifyContent: 'center',
                }}>
                <svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                  <circle cx="12" cy="8" r="4" />
                  <path d="M12 14c-4.4 0-8 2.7-8 6v2h16v-2c0-3.3-3.6-6-8-6z" />
                </svg>
              </button>
              {accountOpen && (
                <div role="menu" style={{
                  position: 'absolute', top: '52px', right: 0,
                  background: 'var(--canvas)', borderRadius: '14px',
                  border: '1px solid var(--border)', boxShadow: 'var(--shadow-menu)',
                  padding: '8px', minWidth: '280px', zIndex: 'var(--z-menu)',
                  maxHeight: 'calc(100svh - 72px)', overflowY: 'auto',
                }}>
                  <div style={{ padding: '8px 12px 10px', borderBottom: '1px solid var(--hairline)', marginBottom: '6px' }}>
                    <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', margin: 0, fontFamily: SF }}>
                      {user?.name || tr('Your account')}
                    </p>
                    {user?.username && (
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', margin: '2px 0 0' }}>@{user.username}</p>
                    )}
                  </div>
                  <AccountLink onNavigate={closeAccount} to="/profile" label={tr('Profile')} icon={User} />
                  {pathname.startsWith('/messages/') && (
                    <div role="presentation" className="account-more">
                      {isElder && <AccountLink onNavigate={closeAccount} to="/family" label={tr('My Family')} icon={Users} />}
                      {isElder && <AccountLink onNavigate={closeAccount} to="/what-i-pass-on" label={tr('My boxes')} icon={ScrollText} />}
                      {showFamilyHome && <AccountLink onNavigate={closeAccount} to="/family-home" label={tr('Family Home')} icon={HeartHandshake} />}
                      {isElder && <AccountLink onNavigate={closeAccount} to="/emergency-contacts" label={tr('Emergency Contacts')} icon={Siren} />}
                      <AccountLink onNavigate={closeAccount} to="/reunion" label={tr('Reunion')} icon={CalendarHeart} />
                      <AccountLink onNavigate={closeAccount} to="/game" label={tr('Peekaboo')} icon={Gamepad2} />
                      <AccountLink onNavigate={closeAccount} to="/how-it-works" label={tr('Guide')} icon={HelpCircle} />
                      <AccountLink onNavigate={closeAccount} to="/feedback" label={tr('Give feedback')} icon={Pencil} />
                    </div>
                  )}
                  <button role="switch" aria-checked={nightOn} onClick={toggleTheme} style={{
                    display: 'flex', width: '100%', alignItems: 'center', justifyContent: 'space-between',
                    minHeight: '44px', padding: '10px 12px', borderRadius: '10px',
                    background: 'none', border: 'none', cursor: 'pointer',
                    color: 'var(--ink)', fontSize: '16px', fontWeight: 500, fontFamily: SF,
                  }}
                    onMouseEnter={e => { e.currentTarget.style.background = 'var(--surface)'; }}
                    onMouseLeave={e => { e.currentTarget.style.background = 'transparent'; }}
                  >
                    <span style={{ display: 'inline-flex', alignItems: 'center', gap: '10px' }}>
                      <Moon size={18} strokeWidth={2} aria-hidden="true" />{tr('Night mode')}
                    </span>
                    <SwitchTrack on={nightOn} />
                  </button>
                  <LanguagePicker align="start" style={{ padding: '2px 4px' }} />
                  <button role="menuitem" onClick={() => { accountButtonRef.current?.focus(); setAccountOpen(false); setConfirmSignOut(true); }} style={{
                    display: 'flex', width: '100%', alignItems: 'center', gap: '10px',
                    padding: '10px 12px', borderRadius: '10px', background: 'none', border: 'none',
                    cursor: 'pointer', color: 'var(--ink-3)', fontSize: '16px', fontWeight: 500,
                    fontFamily: SF, textAlign: 'left',
                  }}
                    onMouseEnter={e => { e.currentTarget.style.background = 'var(--surface)'; }}
                    onMouseLeave={e => { e.currentTarget.style.background = 'transparent'; }}
                  >
                    <LogOut size={18} strokeWidth={2} aria-hidden="true" />{tr('Log out')}
                  </button>
                </div>
              )}
            </div>
          </div>
        )}

        {/* Mobile right — messages, trust, SOS + hamburger */}
        {isMobile && (
          <div style={{ marginLeft: 'auto', display: 'flex', alignItems: 'center', gap: '8px' }}>
            {messagesIcon}
            {bellIcon}
            {trustIcon}
            {isElder && (
              <button className="sos-btn" onClick={pressSos} disabled={sending}
                title={sosCountdown != null
                  ? tr('Tap again to cancel before it sends')
                  : tr('Send an urgent alert to all your emergency contacts')}
                aria-label={sosLabel}
                style={{
                fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: SF,
                padding: '7px 16px', minHeight: '44px', borderRadius: '9999px',
                border: `1.5px solid ${sosSent ? 'var(--blue)' : 'var(--danger-ink)'}`,
                cursor: sending ? 'not-allowed' : 'pointer',
                background: 'transparent',
                color: sosSent ? 'var(--blue-deep)' : 'var(--danger-ink)',
              }}>{sosCountdown != null ? tr('Cancel · {sosCountdown}', { sosCountdown }) : sosSent ? tr('Sent') : sending ? tr('Sending…') : tr('SOS')}</button>
            )}
            <button
              ref={menuButtonRef}
              onClick={() => setMenuOpen(o => !o)}
              aria-label={tr('Menu')}
              aria-expanded={menuOpen}
              style={{
                background: 'none', border: 'none', cursor: 'pointer',
                minWidth: '44px', minHeight: '44px', padding: '8px', marginRight: '-11px',
                display: 'flex', flexDirection: 'column', gap: '4px',
                alignItems: 'center', justifyContent: 'center',
              }}
            >
              <span style={{ display: 'block', width: 22, height: 2, background: menuOpen ? 'var(--blue)' : 'var(--ink)', borderRadius: 2, transition: 'transform 0.2s ease-out, background-color 0.2s ease-out', transform: menuOpen ? 'rotate(45deg) translateY(7px)' : 'none' }} />
              <span style={{ display: 'block', width: 22, height: 2, background: menuOpen ? 'transparent' : 'var(--ink)', borderRadius: 2, transition: 'transform 0.2s ease-out, background-color 0.2s ease-out' }} />
              <span style={{ display: 'block', width: 22, height: 2, background: menuOpen ? 'var(--blue)' : 'var(--ink)', borderRadius: 2, transition: 'transform 0.2s ease-out, background-color 0.2s ease-out', transform: menuOpen ? 'rotate(-45deg) translateY(-7px)' : 'none' }} />
            </button>
          </div>
        )}
      </nav>

      {!isMobile && user && (
        <SideMenu tabs={tabsInSide ? tabs : null} role={user.role} isElder={isElder}
          showFamilyHome={showFamilyHome && !isFamilyRole} pathname={pathname} />
      )}

      {tabsInPage && (
        <div className="tab-band" style={{
          position: 'sticky', top: '60px', zIndex: 'var(--z-sticky)',
          background: 'var(--canvas)', borderBottom: '1px solid var(--border)',
        }}>
          {tabsInPage}
        </div>
      )}

      {/* Mobile drawer */}
      {isMobile && menuOpen && (
        <>
          {/* Backdrop */}
          <div onClick={() => setMenuOpen(false)} style={{
            position: 'fixed', inset: 0, background: 'var(--scrim)',
            zIndex: 'var(--z-scrim)', top: drawerTop,
          }} />
          {/* Drawer */}
          <div ref={drawerRef} style={{
            position: 'fixed', top: drawerTop, left: 0, right: 0,
            maxHeight: `calc(100dvh - ${drawerTop}px)`, overflowY: 'auto', overscrollBehavior: 'contain',
            background: 'var(--canvas)', zIndex: 'var(--z-drawer)',
            padding: '0 24px 24px',
            borderBottom: '1px solid var(--border)',
            boxShadow: '0 8px 24px rgba(0,0,0,0.1)',
          }}>
            {/* Three groups with space between them, so ten rows read as three
                short lists: everyday, your people and safety, then extras. */}
            <MenuLink {...drawerRow} to="/dashboard" label={tr('Dashboard')} icon={Home} />
            <MenuLink {...drawerRow} to="/notifications" label={tr('Notifications') + (newCount > 0 ? ` (${newCount})` : '')} icon={Bell} />
            <MenuLink {...drawerRow} to="/messages" label={tr('Messages') + (unread > 0 ? ` (${unread})` : '')} icon={MessageCircle} />
            {!isFamilyRole && <MenuLink {...drawerRow} to="/trust" label={tr('Trust Score')} icon={TrustShell} />}
            <MenuLink {...drawerRow} to="/profile" label={tr('Profile')} icon={User} />
            {(isElder || showFamilyHome) && <DrawerGap />}
            {isElder && <MenuLink {...drawerRow} to="/family" label={tr('My Family')} icon={Users} />}
            {isElder && <MenuLink {...drawerRow} to="/what-i-pass-on" label={tr('My boxes')} icon={ScrollText} />}
            {showFamilyHome && <MenuLink {...drawerRow} to="/family-home" label={tr('Family Home')} icon={HeartHandshake} />}
            {isElder && <MenuLink {...drawerRow} to="/emergency-contacts" label={tr('Emergency Contacts')} icon={Siren} />}
            <MenuLink {...drawerRow} to="/reunion" label={tr('Reunion')} icon={CalendarHeart} />
            <DrawerGap />
            <MenuLink {...drawerRow} to="/game" label={tr('Peekaboo')} icon={Gamepad2} />
            <MenuLink {...drawerRow} to="/how-it-works" label={tr('Guide')} icon={HelpCircle} />
            <MenuLink {...drawerRow} to="/feedback" label={tr('Give feedback')} icon={Pencil} />
            <button role="switch" aria-checked={nightOn} onClick={toggleTheme} style={{
              display: 'flex', width: '100%', alignItems: 'center', justifyContent: 'space-between',
              padding: '16px 0', border: 'none',
              borderBottom: '1px solid var(--hairline)',
              fontSize: '17px', fontFamily: SF, fontWeight: 500,
              color: 'var(--ink)', background: 'none',
              cursor: 'pointer', textAlign: 'left',
            }}>
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: '14px' }}>
                <Moon size={22} strokeWidth={2} aria-hidden="true" />{tr('Night mode')}
              </span>
              <SwitchTrack on={nightOn} />
            </button>
            <LanguagePicker align="start" style={{ padding: '8px 0', borderBottom: '1px solid var(--hairline)' }} />
            <button onClick={() => { menuButtonRef.current?.focus(); setMenuOpen(false); setConfirmSignOut(true); }} style={{
              display: 'block', width: '100%', textAlign: 'left',
              padding: '16px 0', marginTop: '4px',
              fontSize: '17px', fontFamily: SF, fontWeight: 500,
              color: 'var(--ink-3)', background: 'none', border: 'none',
              cursor: 'pointer',
            }}>{tr('Log out')}</button>
          </div>
        </>
      )}

      <ConfirmDialog
        open={confirmSignOut}
        title={tr('Log out of Towinly?')}
        message={tr('You can log back in any time.')}
        confirmLabel={tr('Log Out')}
        cancelLabel={tr('Stay Logged In')}
        onConfirm={() => { setConfirmSignOut(false); askBeforeLeaving(logout); }}
        onCancel={() => setConfirmSignOut(false)}
      />
    </>
  );
}
