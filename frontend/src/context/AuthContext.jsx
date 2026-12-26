import { useEffect, useState } from 'react';
import posthog from 'posthog-js';
import { AuthContext } from './useAuth';
import {
  clearSession, dropTabSession, leaveSession, noteSessionEnded, openSession, readToken, renewSession, savedToken,
  SIGNED_OUT_EVENT, storeSession,
} from '../lib/session';
import { hasSomethingToLose } from '../lib/leaveQuestion';

// Role, userId and emailVerified come from the signed JWT, never from writable
// localStorage. Absent `ev` (old/grandfathered tokens) = verified.
const userFrom = (token, payload) => (
  { token, role: payload.role, userId: payload.sub, emailVerified: payload.ev !== false }
);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(() => {
    const token = openSession();
    if (!token) return null;
    const payload = readToken(token);
    if (!payload) return null;
    // An expired token would 401/403 on every call and render broken,
    // empty pages — treat it as logged out from the start
    if (payload.exp && payload.exp * 1000 < Date.now()) {
      dropTabSession();
      posthog.reset();
      return null;
    }
    return userFrom(token, payload);
  });

  const login = (token) => {
    const payload = readToken(token);
    if (!payload) return;
    storeSession(token);
    // Only the token is persisted; the rest is always derived from it
    setUser(userFrom(token, payload));
    // Tie analytics events to this user (matches the backend distinct_id).
    posthog.identify(payload.sub, { role: payload.role });
  };

  const logout = () => {
    clearSession();
    setUser(null);
    posthog.reset();
  };

  // Logging out on another tab logs this one out too: on a shared computer it
  // must not stay open. Someone else logging in there changes nothing here, but a
  // newer log-in of the same person (a new password) moves this tab along.
  // A page the browser's Back button brings out of storage heard none of that, so
  // it stays open only if its own person is still the one logged in.
  useEffect(() => {
    if (!user) return undefined;
    const isMine = (token) => token !== null && readToken(token)?.sub === user.userId;
    const follow = (token) => {
      if (token === user.token) return;
      renewSession(token);
      setUser(userFrom(token, readToken(token)));
    };
    const end = () => {
      leaveSession();
      posthog.reset();
      if (hasSomethingToLose()) {
        window.dispatchEvent(new Event(SIGNED_OUT_EVENT));
        return;
      }
      noteSessionEnded();
      setUser(null);
    };
    const onChange = (event) => {
      if (event.key !== 'token') return;
      if (event.newValue === null) end();
      else if (isMine(event.newValue)) follow(event.newValue);
    };
    const onReturn = (event) => {
      if (!event.persisted) return;
      const saved = savedToken();
      if (isMine(saved)) follow(saved);
      else end();
    };
    window.addEventListener('storage', onChange);
    window.addEventListener('pageshow', onReturn);
    return () => {
      window.removeEventListener('storage', onChange);
      window.removeEventListener('pageshow', onReturn);
    };
  }, [user]);

  return (
    <AuthContext.Provider value={{ user, login, logout }}>
      {children}
    </AuthContext.Provider>
  );
}
