import { hasUnsavedWriting } from './session';

let guard = null;

// Chrome calls these listeners in the order they were added, so this one is added
// when the site loads, before the router's. Added later, the router leaves first.
window.addEventListener('popstate', (event) => guard?.onBack(event), true);

/**
 * The page that is open has words to lose.
 * @param {{isWriting: () => boolean, ask: (go: () => void) => void, onBack: (event: Event) => void}} next
 * @returns {() => void} call when that page closes
 */
export function setLeaveGuard(next) {
  guard = next;
  return () => { if (guard === next) guard = null; };
}

/** Whether the open page would lose something, typed or picked, if it closed now. */
export const hasSomethingToLose = () => Boolean(guard?.isWriting()) || hasUnsavedWriting();

/** Do something that clears the page, asking first when half-written words would be lost. */
export function askBeforeLeaving(go) {
  if (guard?.isWriting()) guard.ask(go);
  else go();
}
