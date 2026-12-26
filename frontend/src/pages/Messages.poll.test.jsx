import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import Messages from './Messages';
import api from '../api/axios';

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: { userId: 'me' } }) }));
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: {} }) }));

let rows;
const tick = ms => act(async () => { await vi.advanceTimersByTimeAsync(ms); });
async function openChat(suffix = '') {
  render(<MemoryRouter initialEntries={['/messages/c1' + suffix]}><Routes>
    <Route path="/messages/:connectionId" element={<Messages />} />
  </Routes></MemoryRouter>);
  await tick(0);
}

beforeEach(() => {
  vi.useFakeTimers();
  rows = [{ id: 'm', senderId: 'other', content: 'Hello', createdAt: '2026-12-01T10:00:00' }];
  api.get.mockImplementation(async url => url === '/connections'
    ? { data: [{ id: 'c1', type: 'PEER', status: 'ACTIVE' }] }
    : { data: { content: rows }, headers: { etag: '"1"' } });
  api.post.mockResolvedValue({});
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.clearAllMocks(); vi.useRealTimers(); });

it('a minute of idle private chat sends only one receipt and revalidates the page', async () => {
  await openChat();
  api.get.mockResolvedValue({ status: 304 });
  await tick(60000);
  expect(screen.getByText('Hello')).toBeInTheDocument();
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(api.get.mock.calls.at(-1)[1].headers['If-None-Match']).toBe('"1"');
});
it('retries failed receipts and pauses reads in hidden tabs', async () => {
  api.post.mockRejectedValueOnce(new Error('offline'));
  await openChat();
  const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
  document.dispatchEvent(new Event('visibilitychange'));
  api.get.mockClear();
  await tick(15000);
  expect(api.get).not.toHaveBeenCalled();
  hidden.mockReturnValue(false);
  document.dispatchEvent(new Event('visibilitychange'));
  await tick(0);
  expect(api.post).toHaveBeenCalledTimes(2);
});
it('never stamps family updates', async () => {
  await openChat('?channel=family');
  await tick(5000);
  expect(api.post).not.toHaveBeenCalled();
});
it('updates a read time even when the last row ID stays the same', async () => {
  rows[0].senderId = 'me';
  await openChat();
  rows = [{ ...rows[0], seenAt: '2026-12-01T10:00:01' }];
  await tick(5000);
  expect(screen.getByText(/Seen/)).toBeInTheDocument();
  expect(api.post).not.toHaveBeenCalled();
});
it.each([['ACTIVE', true], ['ENDED', false]])('an %s friendship shows its trust stage: %s', async (status, shown) => {
  api.get.mockImplementation(async url => url === '/connections'
    ? { data: [{ id: 'c1', type: 'HELPER', status, currentTrustLevel: 'TRUSTED' }] }
    : { data: { content: rows }, headers: { etag: '"1"' } });
  await openChat();
  expect(screen.queryAllByText(/Fully trusted/i).length > 0).toBe(shown);
});
