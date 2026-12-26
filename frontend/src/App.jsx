import { BrowserRouter, Routes, Route, Navigate, useNavigate, useLocation, useNavigationType } from 'react-router-dom';
import { AuthProvider } from './context/AuthContext';
import { useAuth } from './context/useAuth';
import { lazy, Suspense, useEffect, useLayoutEffect, useRef } from 'react';
import PageLoadBoundary from './components/PageLoadBoundary';
import { ToastProvider } from './context/ToastContext';
import { SosProvider } from './context/SosContext';
import { ThemeProvider } from './context/ThemeContext';
import Register from './pages/Register';
import Login from './pages/Login';
import Landing from './pages/Landing';
import AdminRoute from './components/AdminRoute';
import { PrivateRoute, PublicRoute, ElderOnly } from './routes/guards';
import SignedOutNotice from './components/SignedOutNotice';
import PhoneAppRedirect from './components/PhoneAppRedirect';
import { pageTitle } from './lib/pageTitle';
import { tr } from './i18n';

// Pages load when first opened (audit 2026-11-17: every page sat in one
// 1.28 MB bundle). The three doors a visitor sees first stay in it.
const ElderDashboard = lazy(() => import('./pages/ElderDashboard'));
const HelperDashboard = lazy(() => import('./pages/HelperDashboard'));
const ProfileEdit = lazy(() => import('./pages/ProfileEdit'));
const ChangePassword = lazy(() => import('./pages/ChangePassword'));
const EmergencyContacts = lazy(() => import('./pages/EmergencyContacts'));
const MyFamily = lazy(() => import('./pages/MyFamily'));
const PassOn = lazy(() => import('./pages/PassOn'));
const PassOnFrom = lazy(() => import('./pages/PassOnFrom'));
const PassOnSheet = lazy(() => import('./pages/PassOnSheet'));
const FamilyHome = lazy(() => import('./pages/FamilyHome'));
const FamilyParent = lazy(() => import('./pages/FamilyParent'));
const Messages = lazy(() => import('./pages/Messages'));
const MessagesInbox = lazy(() => import('./pages/MessagesInbox'));
const Notifications = lazy(() => import('./pages/Notifications'));
const BlockedPeople = lazy(() => import('./pages/BlockedPeople'));
const Admin = lazy(() => import('./pages/Admin'));
const Trust = lazy(() => import('./pages/Trust'));
const Streaks = lazy(() => import('./pages/Streaks'));
const UserProfile = lazy(() => import('./pages/UserProfile'));
const PeekabooGame = lazy(() => import('./pages/PeekabooGame'));
const Reunion = lazy(() => import('./pages/Reunion'));
const ReunionDetail = lazy(() => import('./pages/ReunionDetail'));
const VerifyEmail = lazy(() => import('./pages/VerifyEmail'));
const CheckEmail = lazy(() => import('./pages/CheckEmail'));
const ForgotPassword = lazy(() => import('./pages/ForgotPassword'));
const ResetPassword = lazy(() => import('./pages/ResetPassword'));
const Feedback = lazy(() => import('./pages/Feedback'));
const Guide = lazy(() => import('./pages/Guide'));
const OAuthCallback = lazy(() => import('./pages/OAuthCallback'));
const FinishSetup = lazy(() => import('./pages/FinishSetup'));
const Privacy = lazy(() => import('./pages/Privacy'));
const Terms = lazy(() => import('./pages/Terms'));

// First tab stop on every page (WCAG 2.4.1). The NavBar renders inside each
// page, so a fixed anchor can't work; instead focus jumps to the page's first
// landmark/heading — past the banner, nav and floating helpers.
function SkipLink() {
  const handleSkip = (e) => {
    e.preventDefault();
    const target = document.querySelector('main, [role="main"], h1, h2');
    if (!target) return;
    target.setAttribute('tabindex', '-1');
    target.focus();
    target.scrollIntoView({ block: 'start' });
  };
  return (
    <a href="#main" className="skip-link" onClick={handleSkip}>
      {tr('Skip to main content')}
    </a>
  );
}

const OPEN_TO_ALL = [
  '/feedback', '/how-it-works', '/privacy', '/terms',
  '/verify-email', '/check-email', '/forgot-password', '/reset-password',
];

function BfCacheGuard() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  useEffect(() => {
    const handlePageShow = (e) => {
      if (!e.persisted) return;
      const path = window.location.pathname;
      const isPublic = ['/', '/login', '/register', '/auth/callback', '/auth/setup'].includes(path);
      const isProtected = !isPublic && !OPEN_TO_ALL.includes(path);
      if (isPublic && user) {
        // Login page restored from bfcache while logged in → log out
        // so pressing forward to a protected page requires re-login
        logout();
      } else if (isProtected && !user) {
        navigate('/login', { replace: true });
      }
    };
    window.addEventListener('pageshow', handlePageShow);
    return () => window.removeEventListener('pageshow', handlePageShow);
  }, [user, logout, navigate]);

  return null;
}

function DashboardRouter() {
  const { user } = useAuth();
  if (!user) return <Navigate to="/login" replace />;
  // FAMILY-role users get no discovery/needs/connection surfaces —
  // their dashboard IS the family home (family-in-trust Step 1)
  if (user.role === 'FAMILY') return <FamilyHome />;
  if (user.role === 'HELPER') return <HelperDashboard />;
  return <ElderDashboard />;
}

function ScrollShell({ children }) {
  const { pathname, hash } = useLocation();
  const arrived = useNavigationType();
  const shell = useRef(null);
  const lastPath = useRef(pathname);
  useLayoutEffect(() => {
    document.title = pageTitle(pathname);
    if (lastPath.current === pathname) return;
    lastPath.current = pathname;
    if (arrived !== 'POP' && !hash) shell.current.scrollTop = 0;
  }, [pathname, hash, arrived]);
  // Pages that pin their own bottom UI (landing footer, chat composer, game
  // board, the full-height log-in and sign-up split) manage their own space;
  // everywhere else gets scroll room at the bottom so the Ask AI pill never
  // sits on a page's last buttons.
  const pinsOwnBottom =
    pathname === '/' || pathname === '/game' || pathname.startsWith('/messages/')
    || pathname === '/login' || pathname === '/register';
  return (
    <div
      ref={shell}
      className={pinsOwnBottom ? 'app-scroll' : 'app-scroll app-scroll-clear'}
      style={{ flex: 1, minHeight: 0, overflowY: 'auto' }}
    >
      {children}
    </div>
  );
}

// The Ask AI pill keeps its "Ask AI" label everywhere. On /login the
// bottom-right corner belongs to the form column, so the helper docks
// bottom-left over the hero photo.
const AskAiAssistant = lazy(() => import('./components/AskAiAssistant').catch(() => ({ default: () => null })));

function AskAiDock() {
  const { pathname } = useLocation();
  return (
    <div className={pathname === '/login' || pathname === '/register' ? 'fab-stack fab-stack--askai-left' : 'fab-stack'}>
      <Suspense fallback={null}>
        <AskAiAssistant />
      </Suspense>
    </div>
  );
}

function App() {
  return (
    <AuthProvider>
    <ThemeProvider>
    <ToastProvider>
    <SosProvider>
        <BrowserRouter>
          {/* App shell: any bar above the routes takes its own height and the
              routed content fills whatever viewport space is left, so 100svh
              pages never get pushed off-screen. */}
          <div style={{ display: 'flex', flexDirection: 'column', height: '100svh' }}>
          <SkipLink />
          <BfCacheGuard />
          <SignedOutNotice />
          <PhoneAppRedirect />
          <ScrollShell>
          <PageLoadBoundary>
          <Suspense fallback={null}>
          <Routes>
            <Route path="/" element={<PublicRoute><Landing /></PublicRoute>} />
            <Route path="/register" element={<PublicRoute><Register /></PublicRoute>} />
            <Route path="/login" element={<PublicRoute><Login /></PublicRoute>} />
            <Route path="/feedback" element={<Feedback />} />
            <Route path="/how-it-works" element={<Guide />} />
            <Route path="/auth/callback" element={<OAuthCallback />} />
            <Route path="/auth/setup" element={<FinishSetup />} />
            <Route path="/dashboard" element={<PrivateRoute><DashboardRouter /></PrivateRoute>} />
            <Route path="/profile" element={<PrivateRoute><ProfileEdit /></PrivateRoute>} />
            <Route path="/blocked" element={<PrivateRoute><BlockedPeople /></PrivateRoute>} />
            <Route path="/profile/change-password" element={<PrivateRoute><ChangePassword /></PrivateRoute>} />
            <Route path="/emergency-contacts" element={<ElderOnly><EmergencyContacts /></ElderOnly>} />
            <Route path="/family" element={<ElderOnly><MyFamily /></ElderOnly>} />
            <Route path="/what-i-pass-on" element={<ElderOnly><PassOn /></ElderOnly>} />
            {/* Her saved one-page copy. ElderOnly like the page it belongs to — it is her own
                arrangement, and nobody else's copy to take. */}
            <Route path="/what-i-pass-on/sheet" element={<ElderOnly><PassOnSheet /></ElderOnly>} />
            {/* Reading somebody else's page. PrivateRoute, never ElderOnly — the whole
                point is that her family and her helpers can read it, and none of them
                are elders. The server decides what any one of them may see. */}
            <Route path="/passed-on/:ownerId" element={<PrivateRoute><PassOnFrom /></PrivateRoute>} />
            <Route path="/family-home" element={<PrivateRoute><FamilyHome /></PrivateRoute>} />
            <Route path="/family-home/parent/:elderId" element={<PrivateRoute><FamilyParent /></PrivateRoute>} />
            <Route path="/notifications" element={<PrivateRoute><Notifications /></PrivateRoute>} />
            <Route path="/messages" element={<PrivateRoute><MessagesInbox /></PrivateRoute>} />
            <Route path="/messages/:connectionId" element={<PrivateRoute><Messages /></PrivateRoute>} />
            {/* The daily check-in is an elder's signal to their family that they
                are alright. Helpers have no check-in, so ElderOnly sends them to
                their own dashboard rather than a page that means nothing to them. */}
            <Route path="/streaks" element={<ElderOnly><Streaks /></ElderOnly>} />
            <Route path="/game" element={<PrivateRoute><PeekabooGame /></PrivateRoute>} />
            <Route path="/trust" element={<PrivateRoute><Trust /></PrivateRoute>} />
            <Route path="/reunion" element={<PrivateRoute><Reunion /></PrivateRoute>} />
            <Route path="/reunion/:reunionId" element={<PrivateRoute><ReunionDetail /></PrivateRoute>} />
            <Route path="/user/:id" element={<PrivateRoute><UserProfile /></PrivateRoute>} />
            <Route path="/admin" element={<AdminRoute><Admin /></AdminRoute>} />
            <Route path="/privacy" element={<Privacy />} />
            <Route path="/terms" element={<Terms />} />
            <Route path="/verify-email" element={<VerifyEmail />} />
            <Route path="/check-email" element={<CheckEmail />} />
            <Route path="/forgot-password" element={<ForgotPassword />} />
            <Route path="/reset-password" element={<ResetPassword />} />
            <Route path="*" element={<Navigate to="/login" replace />} />
          </Routes>
          </Suspense>
          </PageLoadBoundary>
          </ScrollShell>
          <AskAiDock />
          </div>
        </BrowserRouter>
    </SosProvider>
    </ToastProvider>
    </ThemeProvider>
    </AuthProvider>
  );
}

export default App;
