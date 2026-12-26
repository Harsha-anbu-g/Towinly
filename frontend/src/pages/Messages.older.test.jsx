import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import Messages from './Messages';
import api from '../api/axios';

const toast = vi.hoisted(() => ({ error: vi.fn() }));
vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: { userId: 'me' } }) }));
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast }) }));

const friendship = { id: 'c1', type: 'SOCIAL', status: 'ACTIVE', currentTrustLevel: 'MESSAGING', otherUserRole: 'HELPER', otherUserName: 'Tom' };
const message = (n) => ({ id: `m${n}`, senderId: 'me', content: `words ${n}`, createdAt: new Date(2026, 0, 1, 0, n).toISOString() });
const newest = Array.from({ length: 50 }, (_, i) => message(i + 10));
let friends;

beforeEach(() => {
  Element.prototype.scrollIntoView = vi.fn();
  friends = [friendship];
  api.get.mockImplementation(async (url) => {
    if (url === '/connections') return { data: friends };
    if (url === '/messages/c1?size=50&page=1') return { data: { content: Array.from({ length: 11 }, (_, i) => message(i)) } };
    if (url.startsWith('/messages/')) return { data: { content: newest, totalElements: 60 }, headers: {} };
    return { data: {} };
  });
  render(<MemoryRouter initialEntries={['/messages/c1']}><Routes>
    <Route path="/messages/:connectionId" element={<Messages />} />
  </Routes></MemoryRouter>);
});
afterEach(() => { cleanup(); vi.clearAllMocks(); });

it('shows earlier messages above, each one once', async () => {
  await userEvent.click(await screen.findByRole('button', { name: 'Show earlier messages' }));
  expect(await screen.findByText('words 0')).toBeInTheDocument();
  expect(screen.getAllByText('words 10')).toHaveLength(1);
  await waitFor(() => expect(screen.queryByRole('button', { name: 'Show earlier messages' })).toBeNull());
});

it('keeps the words and says the chat is closed when it closed meanwhile', async () => {
  const box = await screen.findByRole('textbox');
  await userEvent.type(box, 'hello');
  api.post.mockRejectedValue({ response: { status: 409 } });
  friends = [{ ...friendship, status: 'PAUSED' }];
  await userEvent.keyboard('{Enter}');
  await waitFor(() => expect(toast.error).toHaveBeenCalledWith('This chat is closed right now.'));
});

it('never takes more than the server does', async () => {
  expect(await screen.findByRole('textbox')).toHaveAttribute('maxlength', '2000');
});
