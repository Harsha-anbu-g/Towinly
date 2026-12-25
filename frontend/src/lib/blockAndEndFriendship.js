import { blockPerson } from '../api/blocks';
import { endConnection, findLiveConnectionWith, listMyConnections } from '../api/connections';

/**
 * Block one person, then end any live friendship with them, trying twice. Rejects only when the block
 * itself fails. Resolves to false when they are blocked but a friendship may still be there.
 */
export async function blockAndEndFriendship(personId) {
  const connections = await listMyConnections().catch(() => null);
  await blockPerson(personId);
  if (!connections) return false;
  const live = findLiveConnectionWith(connections, personId);
  if (!live || live.status === 'PENDING') return true;
  const end = () => endConnection(live.id);
  return end().catch(end).then(() => true, () => false);
}
