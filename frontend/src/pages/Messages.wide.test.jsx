import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import Messages from './Messages';
import api from '../api/axios';

vi.mock('../api/axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('../context/useAuth', () => ({ useAuth: () => ({ user: { userId: 'me', role: 'ELDER' } }) }));
vi.mock('../context/useToast', () => ({ useToast: () => ({ toast: { error() {} } }) }));
vi.mock('../components/NavBar', () => ({ default: () => <nav>top bar</nav> }));

const chat = (id, name, unreadCount) => ({
  id, otherUserName: name, otherUserId: `u-${id}`, otherUserRole: 'HELPER', type: 'HELP', status: 'ACTIVE',
  currentTrustLevel: 'MESSAGING', createdAt: '2026-12-01T10:00:00', lastMessagePreview: `Last from ${name}`, unreadCount,
});
let chats;

function laptop(matches) {
  vi.stubGlobal('matchMedia', () => ({ matches, addEventListener() {}, removeEventListener() {} }));
}
async function openChat(path) {
  render(<MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/messages/:connectionId" element={<Messages />} />
  </Routes></MemoryRouter>);
  await act(async () => { await vi.advanceTimersByTimeAsync(0); });
}

beforeEach(() => {
  vi.useFakeTimers();
  chats = [chat('c1', 'Claire', 2), chat('c2', 'Ethan', 3)];
  api.get.mockImplementation(async (url) => {
    if (url === '/connections') return { data: chats };
    if (url.startsWith('/messages/')) return { data: { content: [{ id: `m-${url}`, senderId: 'other', content: `Hello from ${url}`, createdAt: '2026-12-01T10:00:00' }] }, headers: {} };
    return { data: {} };
  });
  api.post.mockResolvedValue({ data: { id: 'sent', senderId: 'me', content: 'Hi', createdAt: '2026-12-01T10:01:00' } });
});
afterEach(() => { cleanup(); vi.unstubAllGlobals(); vi.clearAllMocks(); vi.useRealTimers(); });

it('a phone shows the open chat alone', async () => {
  laptop(false);
  await openChat('/messages/c1');
  expect(screen.queryByRole('complementary')).toBeNull();
  expect(screen.queryByText('top bar')).toBeNull();
  expect(screen.getByLabelText('Message')).toBeInTheDocument();
});

it('a laptop shows the other chats beside the open one, with the open one marked as read', async () => {
  laptop(true);
  await openChat('/messages/c1');
  const list = within(screen.getByRole('complementary', { name: 'Messages' }));
  const open = list.getByRole('button', { current: true });
  expect(open).toHaveTextContent('Claire');
  expect(within(open).queryByText('2')).toBeNull();
  expect(list.getByText('3')).toBeInTheDocument();
});

it('choosing another chat swaps the conversation and keeps the list', async () => {
  laptop(true);
  await openChat('/messages/c1');
  await act(async () => { fireEvent.click(screen.getByRole('button', { name: /Ethan/ })); await vi.advanceTimersByTimeAsync(0); });
  expect(screen.getByRole('button', { current: true })).toHaveTextContent('Ethan');
  expect(api.get.mock.calls.some(([url]) => url.startsWith('/messages/c2'))).toBe(true);
});

it('the list picks up new words after sending and by itself every 15 seconds', async () => {
  laptop(true);
  await openChat('/messages/c1');
  chats = [{ ...chats[0], lastMessagePreview: 'See you Saturday' }, chats[1]];
  fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'See you Saturday' } });
  await act(async () => { fireEvent.click(screen.getByRole('button', { name: 'Send message' })); await vi.advanceTimersByTimeAsync(0); });
  expect(screen.getByRole('complementary')).toHaveTextContent('See you Saturday');
  chats = [chats[0], { ...chats[1], lastMessagePreview: 'Running late' }];
  await act(async () => { await vi.advanceTimersByTimeAsync(15000); });
  expect(screen.getByRole('complementary')).toHaveTextContent('Running late');
});

it('a family thread opens on the Groups tab', async () => {
  laptop(true);
  chats = [{ ...chats[0], sharedWithFamily: true, currentTrustLevel: 'TRUSTED' }, chats[1]];
  await openChat('/messages/c1?channel=family');
  const list = within(screen.getByRole('complementary'));
  expect(list.getByRole('tab', { selected: true })).toHaveTextContent('Groups');
  expect(list.getByRole('button', { current: true })).toHaveTextContent('Family updates');
});

it('a failed refresh keeps the list on screen', async () => {
  laptop(true);
  await openChat('/messages/c1');
  api.get.mockRejectedValue(new Error('offline'));
  await act(async () => { await vi.advanceTimersByTimeAsync(15000); });
  expect(within(screen.getByRole('complementary')).getByText('Ethan')).toBeInTheDocument();
});

it('a half-typed message is still there after looking at another chat', async () => {
  laptop(true);
  await openChat('/messages/c1');
  const go = async (name) => act(async () => { fireEvent.click(screen.getByRole('button', { name })); await vi.advanceTimersByTimeAsync(0); });
  fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'Are you free on' } });
  await go(/Ethan/);
  expect(screen.getByLabelText('Message')).toHaveValue('');
  await go(/Claire/);
  expect(screen.getByLabelText('Message')).toHaveValue('Are you free on');
  await go('Send message');
  await go(/Ethan/);
  await go(/Claire/);
  expect(screen.getByLabelText('Message')).toHaveValue('');
});

it('words that finish sending after a switch do not come back as a draft', async () => {
  laptop(true);
  let finish;
  api.post.mockImplementation(url => (url.endsWith('/send') ? new Promise(done => { finish = done; }) : Promise.resolve({ data: {} })));
  await openChat('/messages/c1');
  const go = async (name) => act(async () => { fireEvent.click(screen.getByRole('button', { name })); await vi.advanceTimersByTimeAsync(0); });
  fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'See you at four' } });
  await go('Send message');
  await go(/Ethan/);
  await act(async () => { finish({ data: { id: 'late', senderId: 'me', content: 'See you at four', createdAt: '2026-12-01T10:01:00' } }); await vi.advanceTimersByTimeAsync(0); });
  await go(/Claire/);
  expect(screen.getByLabelText('Message')).toHaveValue('');
});

it('a message still being sent cannot be sent again after switching away and back', async () => {
  laptop(true);
  let finish;
  api.post.mockImplementation(url => (url.endsWith('/send') ? new Promise(done => { finish = done; }) : Promise.resolve({ data: {} })));
  await openChat('/messages/c1');
  const go = async (name) => act(async () => { fireEvent.click(screen.getByRole('button', { name })); await vi.advanceTimersByTimeAsync(0); });
  fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'See you at four' } });
  await go('Send message');
  await go(/Ethan/);
  await go(/Claire/);
  fireEvent.keyDown(screen.getByLabelText('Message'), { key: 'Enter' });
  expect(api.post.mock.calls.filter(([url]) => url.endsWith('/send'))).toHaveLength(1);
  await act(async () => { finish({ data: { id: 'late', senderId: 'me', content: 'See you at four', createdAt: '2026-12-01T10:01:00' } }); await vi.advanceTimersByTimeAsync(0); });
  expect(screen.getByLabelText('Message')).toHaveValue('');
  await go(/Ethan/);
  await go(/Claire/);
  expect(screen.getByLabelText('Message')).toHaveValue('');
});

it('words that could not be sent are still in the box after a switch', async () => {
  laptop(true);
  let fail;
  api.post.mockImplementation(url => (url.endsWith('/send') ? new Promise((_, no) => { fail = no; }) : Promise.resolve({ data: {} })));
  await openChat('/messages/c1');
  const go = async (name) => act(async () => { fireEvent.click(screen.getByRole('button', { name })); await vi.advanceTimersByTimeAsync(0); });
  fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'See you at four' } });
  await go('Send message');
  await go(/Ethan/);
  await act(async () => { fail(new Error('offline')); await vi.advanceTimersByTimeAsync(0); });
  await go(/Claire/);
  expect(screen.getByLabelText('Message')).toHaveValue('See you at four');
  expect(screen.getByRole('button', { name: 'Send message' })).toBeEnabled();
});

it('searching beside an open chat finds people under the other tabs', async () => {
  laptop(true);
  chats = [chats[0], { ...chat('c3', 'Grace', 0), type: 'PEER', otherUserRole: 'ELDER' }];
  await openChat('/messages/c1');
  fireEvent.change(screen.getByLabelText('Search conversations'), { target: { value: 'Grace' } });
  await act(async () => { await vi.advanceTimersByTimeAsync(300); });
  expect(within(screen.getByRole('complementary')).getByRole('button', { name: /Grace/ })).toBeInTheDocument();
});
