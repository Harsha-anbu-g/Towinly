import { flushSync } from 'react-dom';

/**
 * Closes a question on the page and puts the keyboard back on the button that opened it.
 * @param {() => void} close hides the question
 * @param {string} openerId id of the button that returns when the question closes
 */
export function closeAndFocus(close, openerId) {
  flushSync(close);
  document.getElementById(openerId)?.focus();
}
