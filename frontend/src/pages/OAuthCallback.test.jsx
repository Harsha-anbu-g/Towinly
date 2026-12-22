import { StrictMode } from 'react';
import { beforeEach, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import OAuthCallback from './OAuthCallback';
import { exchangeSignInCode } from '../api/auth';
import { markGoogleStart, startedGoogleHere } from '../lib/session';

vi.mock('../api/auth', () => ({ exchangeSignInCode: vi.fn() }));
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ login: vi.fn() }) }));

beforeEach(() => {
  localStorage.clear();
  vi.clearAllMocks();
});

const open = () => render(
  <StrictMode>
    <MemoryRouter initialEntries={['/auth/callback?code=abc']}>
      <Routes>
        <Route path="/auth/callback" element={<OAuthCallback />} />
        <Route path="/auth/setup" element={<p>setup page</p>} />
      </Routes>
    </MemoryRouter>
  </StrictMode>,
);

it('refuses a sign-in link this browser did not ask for', async () => {
  open();
  expect(await screen.findByText('Could not connect with Google. Please try again.')).toBeInTheDocument();
  expect(exchangeSignInCode).not.toHaveBeenCalled();
});

it('finishes a sign-in that started here, and only once', async () => {
  markGoogleStart();
  exchangeSignInCode.mockResolvedValue({ status: 'NEEDS_ONBOARDING' });
  open();
  await waitFor(() => expect(screen.getByText('setup page')).toBeInTheDocument());
  expect(startedGoogleHere()).toBe(false);
});
