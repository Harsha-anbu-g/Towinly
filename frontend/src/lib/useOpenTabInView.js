import { useEffect, useRef } from 'react';

/**
 * Keeps the open tab on screen when the tab row is wider than the window.
 * @param {string} tab the open tab
 * @returns {import('react').RefObject<HTMLElement>} goes on the tab row
 */
export function useOpenTabInView(tab) {
  const row = useRef(null);
  useEffect(() => {
    const open = row.current?.querySelector('[aria-selected="true"]');
    if (!open) return;
    const rowBox = row.current.getBoundingClientRect();
    const tabBox = open.getBoundingClientRect();
    row.current.scrollLeft += tabBox.left - rowBox.left - (rowBox.width - tabBox.width) / 2;
  }, [tab]);
  return row;
}
