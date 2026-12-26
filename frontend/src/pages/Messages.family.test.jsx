import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Link, MemoryRouter, Route, Routes } from 'react-router-dom';
import Messages from './Messages';
import api from '../api/axios';

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: { userId: 'me' } }) }));
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: {} }) }));

const LOCKED = /Messages unlock at the next trust step/;

function openChat(openToFamily) {
  const friendship = {
    id: 'c1', type: 'SOCIAL', status: 'ACTIVE', currentTrustLevel: 'DISCOVERED', otherUserRole: 'ELDER', openToFamily,
  };
  api.get.mockImplementation(async url => url === '/connections'
    ? { data: [friendship] }
    : { data: { content: [] }, headers: {} });
  render(<MemoryRouter initialEntries={['/messages/c1']}><Link to="/profile">Profile</Link><Routes>
    <Route path="/messages/:connectionId" element={<Messages />} />
  </Routes></MemoryRouter>);
}

beforeEach(() => { api.post.mockResolvedValue({}); });
afterEach(() => { cleanup(); vi.clearAllMocks(); });

it('family can write in their new friendship before its first trust step', async () => {
  openChat(true);
  expect(await screen.findByRole('textbox')).toBeInTheDocument();
  expect(screen.queryByText(LOCKED)).toBeNull();
});

it('anyone else still waits for the next trust step', async () => {
  openChat(false);
  expect(await screen.findByText(LOCKED)).toBeInTheDocument();
  expect(screen.queryByRole('textbox')).toBeNull();
});

it('opens by itself once the other person agrees to the step', async () => {
  let level = 'DISCOVERED';
  openChat(false);
  api.get.mockImplementation(async url => url === '/connections'
    ? { data: [{ id: 'c1', type: 'SOCIAL', status: 'ACTIVE', currentTrustLevel: level, otherUserRole: 'ELDER' }] }
    : { data: { content: [] }, headers: {} });
  expect(await screen.findByText(LOCKED)).toBeInTheDocument();
  level = 'MESSAGING';
  await waitFor(() => expect(screen.getByRole('textbox')).toBeInTheDocument(), { timeout: 8000 });
}, 10000);

it('asks before an unsent message is left behind', async () => {
  openChat(true);
  fireEvent.change(await screen.findByRole('textbox'), { target: { value: 'Hello' } });
  fireEvent.click(screen.getByRole('link', { name: 'Profile' }));
  expect(await screen.findByText('Leave without saving?')).toBeInTheDocument();
});

it('asks when the Back button on the page would drop an unsent message', async () => {
  openChat(true);
  fireEvent.change(await screen.findByRole('textbox'), { target: { value: 'Hello' } });
  fireEvent.click(screen.getByRole('button', { name: 'Back' }));
  expect(await screen.findByText('Leave without saving?')).toBeInTheDocument();
});
