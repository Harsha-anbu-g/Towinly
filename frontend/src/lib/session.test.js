import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  clearGoogleStart, clearSession, dropTabSession, hasUnsavedWriting, leaveSession, markGoogleStart, openSession,
  readToken, resetTab, sessionToken, startedGoogleHere, storeSession, takeSessionEnded,
} from './session';

beforeEach(() => { localStorage.clear(); resetTab(); });

describe('one session for the website and the phone web app', () => {
  it('logging out signs both out', () => {
    localStorage.setItem('token', 'a');
    localStorage.setItem('towin-token', 'a');
    clearSession();
    expect(localStorage.getItem('token')).toBeNull();
    expect(localStorage.getItem('towin-token')).toBeNull();
  });

  it('a new sign-in never leaves the last person in the app', () => {
    localStorage.setItem('towin-token', 'first person');
    storeSession('second person');
    expect(localStorage.getItem('towin-token')).toBe('second person');
  });

  it('does not sign the app in when it was not in use', () => {
    storeSession('a');
    expect(localStorage.getItem('towin-token')).toBeNull();
  });
});

describe('reading who a log-in belongs to', () => {
  it('understands the letters a real one is written with', () => {
    const payload = btoa(JSON.stringify({ sub: 'margaret', name: '???>>>' }))
    expect(payload).toMatch(/[+/]/)
    const asSent = payload.replace(/\+/g, '-').replace(/\//g, '_').replace(/=/g, '')
    expect(readToken(`x.${asSent}.x`).sub).toBe('margaret')
    expect(readToken('not a log-in')).toBeNull()
  })
})

describe('two people in one browser', () => {
  it('keeps each tab on the person it shows', () => {
    localStorage.setItem('token', 'margaret');
    openSession();
    localStorage.setItem('token', 'rose');
    expect(sessionToken()).toBe('margaret');
  });

  it('never logs the other person out when this session ends', () => {
    localStorage.setItem('token', 'margaret');
    openSession();
    localStorage.setItem('token', 'rose');
    dropTabSession();
    expect(localStorage.getItem('token')).toBe('rose');
    expect(sessionToken()).toBeNull();
  });

  it('never picks up the next person after this tab was logged out', () => {
    storeSession('margaret');
    clearSession();
    localStorage.setItem('token', 'rose');
    expect(sessionToken()).toBeNull();
  });

  it('moves this tab to the person who logs in here', () => {
    localStorage.setItem('token', 'margaret');
    openSession();
    storeSession('rose');
    expect(sessionToken()).toBe('rose');
  });
});

describe('a tab keeps its own person', () => {
  const tokenOf = (sub, n = 0) => `x.${btoa(JSON.stringify({ sub, n }))}.x`;
  const reload = () => {
    const kept = sessionStorage.getItem('tab-person');
    resetTab();
    if (kept) sessionStorage.setItem('tab-person', kept);
    return openSession();
  };

  it('and opens logged out, saying so, once someone else has logged in elsewhere', () => {
    sessionStorage.removeItem('sessionExpired');
    localStorage.setItem('token', tokenOf('margaret'));
    openSession();
    localStorage.setItem('token', tokenOf('rose'));
    expect(openSession()).toBe(tokenOf('margaret'));
    expect(reload()).toBeNull();
    expect(sessionToken()).toBeNull();
    expect(sessionStorage.getItem('sessionExpired')).toBe('1');
    expect(reload()).toBeNull();
    expect(localStorage.getItem('token')).toBe(tokenOf('rose'));
  });

  it('never keeps a log-in where a log-out cannot reach it', () => {
    storeSession(tokenOf('margaret'));
    expect(JSON.stringify({ ...sessionStorage })).not.toContain(tokenOf('margaret'));
  });

  it('and does not become the other one after its own log-in was refused', () => {
    localStorage.setItem('token', tokenOf('margaret'));
    openSession();
    localStorage.setItem('token', tokenOf('rose'));
    dropTabSession();
    expect(reload()).toBeNull();
    storeSession(tokenOf('margaret', 1));
    expect(reload()).toBe(tokenOf('margaret', 1));
  });

  it('and leaves the other one alone when the password is changed here', () => {
    localStorage.setItem('token', tokenOf('margaret'));
    openSession();
    localStorage.setItem('token', tokenOf('rose'));
    storeSession(tokenOf('margaret', 1));
    expect(sessionToken()).toBe(tokenOf('margaret', 1));
    expect(localStorage.getItem('token')).toBe(tokenOf('rose'));
  });

  it('takes the newer log-in of the same person after a reload', () => {
    localStorage.setItem('token', tokenOf('margaret'));
    openSession();
    localStorage.setItem('token', tokenOf('margaret', 1));
    expect(reload()).toBe(tokenOf('margaret', 1));
  });

  it.each([
    ['ended on another tab', () => { localStorage.removeItem('token'); leaveSession(); }],
    ['was refused while nobody else was in', dropTabSession],
  ])('and never opens as the next one after its log-in %s', (_how, end) => {
    sessionStorage.removeItem('sessionExpired');
    localStorage.setItem('token', tokenOf('margaret'));
    openSession();
    end();
    expect(localStorage.getItem('token')).toBeNull();
    localStorage.setItem('token', tokenOf('rose'));
    expect(reload()).toBeNull();
    expect(sessionStorage.getItem('sessionExpired')).toBe('1');
    storeSession(tokenOf('rose'));
    expect(reload()).toBe(tokenOf('rose'));
  });

  it('says why once, and never after a new log-in that skipped the log-in page', () => {
    localStorage.setItem('token', tokenOf('margaret'));
    openSession();
    localStorage.setItem('token', tokenOf('rose'));
    reload();
    expect(takeSessionEnded()).toBe(true);
    expect(takeSessionEnded()).toBe(false);
    reload();
    storeSession(tokenOf('margaret', 1));
    clearSession();
    expect(takeSessionEnded()).toBe(false);
  });

  it('until that person logs out here', () => {
    storeSession(tokenOf('margaret'));
    clearSession();
    localStorage.setItem('token', tokenOf('rose'));
    expect(reload()).toBe(tokenOf('rose'));
  });

  it('is logged out by a reload once everybody was logged out', () => {
    localStorage.setItem('token', tokenOf('margaret'));
    openSession();
    localStorage.removeItem('token');
    expect(reload()).toBeNull();
  });
});

describe('half-written words', () => {
  const typeInto = (html, value) => {
    document.body.innerHTML = html;
    const box = document.body.firstChild;
    box.value = value;
    return box;
  };
  const type = (box) => box.dispatchEvent(new Event('input', { bubbles: true }));

  it('count in a short box too, once someone typed there', () => {
    const box = typeInto('<input type="text">', 'Nina');
    expect(hasUnsavedWriting()).toBe(false);
    type(box);
    expect(hasUnsavedWriting()).toBe(true);
    box.value = '';
    expect(hasUnsavedWriting()).toBe(false);
  });

  it('do not include a saved text nobody touched', () => {
    const box = typeInto('<textarea></textarea>', 'I like cards');
    expect(hasUnsavedWriting()).toBe(false);
    type(box);
    expect(hasUnsavedWriting()).toBe(true);
  });

  it('do not include a password or a search', () => {
    type(typeInto('<input type="password">', 'secret'));
    expect(hasUnsavedWriting()).toBe(false);
    type(typeInto('<input type="search">', 'milk'));
    expect(hasUnsavedWriting()).toBe(false);
  });
});

describe('a Google sign-in started in this browser', () => {
  it('counts for fifteen minutes and once', () => {
    expect(startedGoogleHere()).toBe(false);
    markGoogleStart();
    expect(startedGoogleHere()).toBe(true);
    vi.useFakeTimers({ now: Date.now() + 16 * 60 * 1000 });
    expect(startedGoogleHere()).toBe(false);
    vi.useRealTimers();
    clearGoogleStart();
    expect(startedGoogleHere()).toBe(false);
  });
});

describe('a browser that blocks storage', () => {
  it('keeps the log-in on this tab only and never breaks', () => {
    const denied = () => { throw new DOMException('denied', 'SecurityError'); };
    const spies = ['getItem', 'setItem', 'removeItem'].map((name) => vi.spyOn(Storage.prototype, name).mockImplementation(denied));
    expect(openSession()).toBeNull();
    storeSession('mine');
    expect(sessionToken()).toBe('mine');
    clearSession();
    expect(sessionToken()).toBeNull();
    spies.forEach((spy) => spy.mockRestore());
  });
});
