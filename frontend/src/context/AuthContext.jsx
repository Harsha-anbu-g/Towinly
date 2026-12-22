import { useEffect, useState } from 'react';
import posthog from 'posthog-js';
import { AuthContext } from './useAuth';
import { clearSession, hasUnsavedWriting, openSession, SIGNED_OUT_EVENT, storeSession } from '../lib/session';

function parseJwtPayload(token) {
  try {
    return JSON.parse(atob(token.split('.')[1]));
  } catch {
    return null;
  }
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(() => {
    const token = openSession();
    if (!token) return null;
    const payload = parseJwtPayload(token);
    if (!payload) return null;
    // An expired token would 401/403 on every call and render broken,
    // empty pages — treat it as logged out from the start
    if (payload.exp && payload.exp * 1000 < Date.now()) {
      clearSession();
      return null;
    }
    // Role, userId and emailVerified come from the signed JWT — not from
    // writable localStorage. Absent `ev` (old/grandfathered tokens) = verified.
    return { token, role: payload.role, userId: payload.sub, emailVerified: payload.ev !== false };
  });

  const login = (token) => {
    const payload = parseJwtPayload(token);
    if (!payload) return;
    storeSession(token);
    // Only the token is persisted; the rest is always derived from it
    setUser({ token, role: payload.role, userId: payload.sub, emailVerified: payload.ev !== false });
    // Tie analytics events to this user (matches the backend distinct_id).
    posthog.identify(payload.sub, { role: payload.role });
  };

  const logout = () => {
    clearSession();
    setUser(null);
    posthog.reset();
  };

  // Logging out on another tab logs this one out too: on a shared computer it
  // must not stay open. Someone else logging in there changes nothing here.
  useEffect(() => {
    const onChange = (event) => {
      const loggedOutElsewhere = event.key === 'token' && event.newValue === null;
      if (!loggedOutElsewhere || !user) return;
      clearSession();
      if (hasUnsavedWriting()) window.dispatchEvent(new Event(SIGNED_OUT_EVENT));
      else setUser(null);
    };
    window.addEventListener('storage', onChange);
    return () => window.removeEventListener('storage', onChange);
  }, [user]);

  return (
    <AuthContext.Provider value={{ user, login, logout }}>
      {children}
    </AuthContext.Provider>
  );
}
