import { NO_CAPTURE } from '../lib/analytics';

/** The full words for a screen reader. An aria-label would put them in session recordings, which mask text only. */
export default function Spoken({ words, children }) {
  return (
    <>
      <span aria-hidden="true" style={{ display: 'contents' }}>{children}</span>
      <span className={`sr-only ${NO_CAPTURE}`}>{words}</span>
    </>
  );
}
