import { beforeEach, expect, it, vi } from 'vitest';
import api from './axios';
import { listAdminUsers } from './admin';

vi.mock('./axios', () => ({ default: { get: vi.fn() } }));
beforeEach(() => vi.clearAllMocks());

const rows = (from, n) => Array.from({ length: n }, (_, i) => ({ id: `u${from + i}` }));

it('reads every page and keeps each row once', async () => {
  api.get.mockResolvedValueOnce({ data: rows(0, 100) }).mockResolvedValueOnce({ data: rows(99, 21) });
  expect(await listAdminUsers()).toHaveLength(120);
  expect(api.get.mock.calls.map(([, { params }]) => params.page)).toEqual([0, 1]);
});

it('stops at the limit and passes a failure on', async () => {
  api.get.mockImplementation(async (_url, { params }) => ({ data: rows(params.page * 100, 100) }));
  expect(await listAdminUsers()).toHaveLength(2000);
  api.get.mockReset().mockRejectedValue(new Error('down'));
  await expect(listAdminUsers()).rejects.toThrow('down');
});
