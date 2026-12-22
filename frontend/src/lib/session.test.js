import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  clearGoogleStart, clearSession, dropTabSession, hasUnsavedWriting, markGoogleStart, openSession, sessionToken,
  startedGoogleHere, storeSession,
} from './session';

beforeEach(() => { clearSession(); localStorage.clear(); });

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
