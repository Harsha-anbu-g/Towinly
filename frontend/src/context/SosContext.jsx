import { useEffect, useRef, useState } from 'react';
import { sendSos } from '../api/emergency';
import { tr } from '../i18n';
import {
  forgetSos, isTooOld, mayHaveSosOut, noteSosMayBeOut, rememberSos, unfinishedSos,
} from '../lib/pendingSos';
import { useSosCountdown } from '../lib/useSosCountdown';
import {
  failedSosMayBeOut, SOS_NOTICE_MS, sosFailedMessage, sosMayBeOut, sosMaybeSentMessage, sosSentMessage,
} from '../lib/sosOutcome';
import { useAuth } from './useAuth';
import { SosContext } from './useSos';
import { useToast } from './useToast';

const SENT_LABEL_MS = 5000;
const COUNTDOWN_SECONDS = 5;
const NOT_SENT_NOTICE_MS = 60000;
const DOUBLE_PRESS_MS = 600;
const SAME_KEY_PRESS_MS = 50;

/** Holds the SOS countdown above the pages, so moving to another page never stops it. */
export function SosProvider({ children }) {
  const { user } = useAuth();
  const { toast } = useToast();
  const [sending, setSending] = useState(false);
  const [sent, setSent] = useState(false);
  const inFlight = useRef(null);
  const lastPressAt = useRef(0);
  const dueAt = useRef(0);
  const heldKeyAt = useRef(0);
  const userId = user?.userId ?? null;

  const sayItDidNotFinish = (words) => {
    forgetSos();
    toast.error(words, { duration: NOT_SENT_NOTICE_MS });
  };
  const saySosWasNotSent = () => sayItDidNotFinish(sosFailedMessage());

  async function deliver() {
    setSending(true);
    try {
      const answer = await sendSos();
      const outcome = sosSentMessage(answer);
      forgetSos();
      if (sosMayBeOut(answer)) noteSosMayBeOut(userId);
      if (outcome.ok) {
        setSent(true);
        setTimeout(() => setSent(false), SENT_LABEL_MS);
      }
      return outcome;
    } catch (err) {
      setSent(false);
      if (err?.leavingPage) rememberSos(userId, Date.now());
      else forgetSos();
      if (failedSosMayBeOut(err)) noteSosMayBeOut(userId);
      return { ok: false, failed: true, text: sosFailedMessage(err) };
    } finally {
      setSending(false);
      inFlight.current = null;
    }
  }

  function send() {
    if (!inFlight.current) {
      rememberSos(userId, Date.now(), true);
      inFlight.current = deliver();
    }
    return inFlight.current;
  }

  async function sendAndSay() {
    if (isTooOld(dueAt.current)) { saySosWasNotSent(); return; }
    const outcome = await send();
    const say = outcome.ok ? toast.success : outcome.failed ? toast.error : toast.warn;
    say(outcome.text, { duration: SOS_NOTICE_MS });
  }

  const { countdown, start, cancel } = useSosCountdown(sendAndSay, COUNTDOWN_SECONDS);

  const startCountdown = (due, from) => {
    dueAt.current = due;
    start(from);
  };

  function press(event) {
    const madeByHeldKey = !event?.detail && Date.now() - heldKeyAt.current < SAME_KEY_PRESS_MS;
    if (madeByHeldKey) return;
    const sinceLastPress = Date.now() - lastPressAt.current;
    lastPressAt.current = Date.now();
    if (inFlight.current || sinceLastPress < DOUBLE_PRESS_MS) return;
    if (cancel()) {
      forgetSos();
      toast.info(mayHaveSosOut(userId) ? tr('The second SOS was cancelled.') : tr('SOS cancelled. Nothing was sent.'));
      return;
    }
    const due = Date.now() + COUNTDOWN_SECONDS * 1000;
    rememberSos(userId, due);
    startCountdown(due);
  }

  /** Sends straight away, for a button that already says so. Any countdown is dropped. */
  function sendNow() {
    cancel();
    return send();
  }

  useEffect(() => {
    const left = unfinishedSos();
    if (!left) return;
    const canStillSend = !left.stale && left.userId === userId;
    if (left.onItsWay) {
      if (!canStillSend) {
        sayItDidNotFinish(sosMaybeSentMessage());
        noteSosMayBeOut(left.userId);
        return;
      }
      dueAt.current = left.dueAt;
      sendAndSay();
      return;
    }
    if (!canStillSend) { saySosWasNotSent(); return; }
    const secondsLeft = Math.min(COUNTDOWN_SECONDS, Math.max(3, Math.ceil((left.dueAt - Date.now()) / 1000)));
    startCountdown(Date.now() + secondsLeft * 1000, secondsLeft);
  }, []); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    const noteHeldKey = (event) => {
      // Holding Enter presses again and again. Space presses once, when it is let go.
      if (event.repeat && event.key === 'Enter') heldKeyAt.current = Date.now();
    };
    window.addEventListener('keydown', noteHeldKey, true);
    return () => window.removeEventListener('keydown', noteHeldKey, true);
  }, []);

  const armedFor = useRef(userId);
  useEffect(() => {
    if (armedFor.current === userId) return;
    armedFor.current = userId;
    if (cancel()) saySosWasNotSent();
  });

  return (
    <SosContext.Provider value={{ countdown, press, sendNow, sending, sent }}>
      {children}
      <p role="alert" className="sr-only">
        {countdown !== null && tr('SOS is about to be sent. Press the button again to cancel.')}
      </p>
      {countdown !== null && (
        <button type="button" className="sos-float" onClick={press}>
          {tr('Sending in {sosCountdown}, tap to cancel', { sosCountdown: countdown })}
        </button>
      )}
    </SosContext.Provider>
  );
}
