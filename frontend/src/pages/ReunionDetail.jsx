// One reunion: the ladder, where it stands, and the panel for the current
// step. Nothing moves without the elder's click on steps 3 and 4; the day and
// the send-off are either side's; the elder can stop at any time, the
// organiser can step down before the day.
import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import NavBar from '../components/NavBar';
import ConfirmDialog from '../components/ConfirmDialog';
import LeaveDialog from '../components/LeaveDialog';
import GuestList from '../components/reunion/GuestList';
import OrganiserPicker from '../components/reunion/OrganiserPicker';
import PlanCard from '../components/reunion/PlanCard';
import ReunionLadder from '../components/reunion/ReunionLadder';
import { advanceReunion, closeReunion, getReunion, reunionErrorLine, stepDownFromReunion, stopReunion } from '../api/reunions';
import { useToast } from '../context/useToast';
import { STEP_NAMES, nextAction, stepExplain, stepIndex } from '../lib/reunionSteps';
import { hasUnsavedWriting } from '../lib/session';
import { tr } from '../i18n';

const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;
const MODE_FOR = { FINDING: 'finding', PLAN: 'plan', DAY: 'day', SEND_OFF: 'sendoff' };

export default function ReunionDetail() {
  const { reunionId } = useParams();
  const navigate = useNavigate();
  const { toast } = useToast();
  const [reunion, setReunion] = useState(null);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const sending = useRef(false);
  const [thankYou, setThankYou] = useState('');
  const [planWriting, setPlanWriting] = useState(false);
  const guestArea = useRef(null);
  const [ask, setAsk] = useState(null); // 'stop' | 'stepDown' | 'dayOver'

  const load = useCallback(() => {
    setFailed(false);
    return getReunion(reunionId).then(setReunion).catch(() => setFailed(true));
  }, [reunionId]);
  useEffect(() => { load(); }, [load]);

  async function run(work, fallback, after) {
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    try {
      const fresh = await work();
      if (after) after(fresh); else setReunion(fresh);
    } catch (err) {
      toast.error(reunionErrorLine(err, fallback));
      if (err?.response) getReunion(reunionId).then(setReunion).catch(() => {});
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }

  if (failed || !reunion) {
    return (
      <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
        <NavBar />
        <main className="page">
          {failed ? (
            <p style={{ color: 'var(--ink-slate)' }}>
              {tr('Could not load this reunion.')}{' '}
              <button type="button" className="btn-text" onClick={load}>{tr('Try again')}</button>
            </p>
          ) : (
            <p style={{ color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>
          )}
        </main>
      </div>
    );
  }

  const isElder = reunion.myRole === 'ELDER';
  const step = reunion.step;
  const idx = stepIndex(step);
  const stopped = step === 'STOPPED';
  const done = step === 'DONE';
  const over = stopped || done;
  const action = nextAction(reunion, reunion.myRole);
  const canEditGuests = !isElder && (step === 'FINDING' || step === 'PLAN');
  const mode = MODE_FOR[step] ?? 'read';
  const sub = [reunion.years, reunion.city].filter(Boolean).join(' · ');
  const withLine = isElder
    ? (reunion.organiserName ? tr('{name} is planning it', { name: reunion.organiserName }) : null)
    : tr('For {name}', { name: reunion.elderName });

  const moveOn = () => run(
    () => advanceReunion({ reunionId, from: step, plannedOn: reunion.plannedOn, venue: reunion.venue }),
    tr('Could not do that right now. Please try again.'),
    (fresh) => { setReunion(fresh); setAsk(null); }
  );
  const onNext = () => {
    if (action.closes) return run(() => closeReunion({ reunionId, thankYou: thankYou.trim() }), tr('Could not do that right now. Please try again.'));
    if (step === 'DAY' && !reunion.arrivedCount) return setAsk('dayOver');
    return moveOn();
  };
  const onStop = () => run(() => stopReunion(reunionId), tr('Could not do that right now. Please try again.'), (fresh) => { setReunion(fresh); setAsk(null); });
  const onStepDown = () => run(() => stepDownFromReunion(reunionId), tr('Could not do that right now. Please try again.'), () => {
    setAsk(null);
    toast.success(tr('You stepped down. The elder has been told.'));
    navigate('/reunion');
  });

  const isWriting = () => planWriting || hasUnsavedWriting(guestArea.current)
    || (step === 'SEND_OFF' && thankYou.trim() !== '');

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
      <NavBar />
      <LeaveDialog isWriting={isWriting} />
      <main className="page">
        <Link to="/reunion" className="page-back">{tr('All reunions')}</Link>
        <div className="split">
        <div className="split-side">
        <h1 className="page-title" style={{ margin: 0 }}>
          {reunion.institution}
        </h1>
        {sub && <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '6px 0 0' }}>{sub}</p>}
        {withLine && <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '4px 0 0' }}>{withLine}</p>}
        {reunion.note && (
          <div style={{ marginTop: 16 }}>
            <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: 0 }}>{tr('Names you remember')}</p>
            <p style={{ fontSize: 17, color: 'var(--ink-slate)', lineHeight: 1.55, margin: '4px 0 0', whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{reunion.note}</p>
          </div>
        )}

        <section style={{ marginTop: 24 }} aria-label={tr('Where this reunion stands')}>
          <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: stopped ? 'var(--ink-4)' : 'var(--blue-deep)', margin: 0 }}>
            {stopped ? tr('Stopped') : tr('Step {n} of 7 · {name}', { n: idx + 1, name: tr(STEP_NAMES[idx]) })}
          </p>
          {!stopped && <div style={{ marginTop: 10 }}><ReunionLadder stepIndex={idx} done={done} /></div>}
          <p style={{ fontSize: 17, color: 'var(--ink-slate)', lineHeight: 1.55, margin: '12px 0 0' }}>
            {stopped ? tr('This reunion was stopped.') : stepExplain(idx, isElder)}
          </p>
        </section>

        </div>

        <div className="split-main">
        <div style={{ display: 'grid', gap: 16, marginTop: 24 }}>
          {step === 'ORGANISER' && isElder && <OrganiserPicker reunionId={reunionId} onChosen={setReunion} />}

          {(step === 'PLAN' || step === 'DAY') && (
            <PlanCard reunion={reunion} canEdit={!isElder && step === 'PLAN'} onChange={setReunion} onWriting={setPlanWriting} />
          )}

          {step !== 'ORGANISER' && (
            <div ref={guestArea}>
              <GuestList reunion={reunion} mode={mode} canEdit={canEditGuests} addPrimary={step === 'FINDING'} onChange={setReunion} />
            </div>
          )}

          {step === 'SEND_OFF' && (
            <section className="card" style={{ padding: 24 }}>
              <label htmlFor="thank-you" style={{ display: 'block', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', marginBottom: 6 }}>{tr('A thank-you to your guests')}</label>
              <textarea id="thank-you" className="field" rows={3} value={thankYou} onChange={(e) => setThankYou(e.target.value)} style={{ resize: 'vertical' }} />
              <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '6px 0 0' }}>{tr('We keep this with the reunion. Please pass it on to your guests yourself.')}</p>
            </section>
          )}

          {done && (
            <section className="card" style={{ padding: 24 }}>
              {reunion.thankYou && <p style={{ fontSize: 17, color: 'var(--ink)', lineHeight: 1.6, margin: 0, fontStyle: 'italic' }}>“{reunion.thankYou}”</p>}
              <p style={{ color: 'var(--ink-slate)', lineHeight: 1.6, margin: reunion.thankYou ? '12px 0 0' : 0 }}>
                {tr('{count} came, and every one of them got home.', { count: reunion.arrivedCount ?? 0 })}
              </p>
              {isElder && (
                <Link to="/what-i-pass-on" className="btn-text" style={{ padding: '10px 0', marginTop: 8, display: 'inline-flex', fontSize: 16 }}>
                  {tr('Keep the story in your box')} →
                </Link>
              )}
            </section>
          )}

        </div>
        </div>

        <div className="split-side">
        <div style={{ display: 'grid', gap: 16, marginTop: 16 }}>
          {action.show && (
            <div>
              <button type="button" className="btn-primary" disabled={!action.enabled || busy} onClick={onNext}>{action.label}</button>
              {!action.enabled && action.reason && (
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', lineHeight: 1.5, margin: '8px 0 0' }}>{action.reason}</p>
              )}
            </div>
          )}

          <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
            {isElder && !over && (
              <button type="button" className="btn-text" style={{ color: 'var(--danger-ink)' }} onClick={() => setAsk('stop')} disabled={busy}>{tr('Stop this reunion')}</button>
            )}
            {!isElder && (step === 'FINDING' || step === 'PLAN') && (
              <button type="button" className="btn-text" onClick={() => setAsk('stepDown')} disabled={busy}>{tr('Step down from planning')}</button>
            )}
          </div>
        </div>
        </div>
        </div>

        <ConfirmDialog
          open={ask === 'dayOver'}
          title={tr('Is the day over?')}
          message={tr('Nobody is marked as arrived yet. You can still do that on the next step.')}
          confirmLabel={tr('Yes, it is over')}
          cancelLabel={tr('Not yet')}
          loading={busy}
          onConfirm={moveOn}
          onCancel={() => setAsk(null)}
        />
        <ConfirmDialog
          open={ask === 'stop'}
          title={tr('Stop this reunion?')}
          message={reunion.organiserId
            ? tr('Your organiser will be told. The guest list stays, and you can wish again later.')
            : tr('The guest list stays, and you can wish again later.')}
          confirmLabel={tr('Stop it')}
          cancelLabel={tr('Keep going')}
          danger
          loading={busy}
          onConfirm={onStop}
          onCancel={() => setAsk(null)}
        />
        <ConfirmDialog
          open={ask === 'stepDown'}
          title={tr('Step down from planning?')}
          message={tr('{name} will be asked to choose someone else. The guest list stays.', { name: reunion.elderName })}
          confirmLabel={tr('Step down')}
          cancelLabel={tr('Keep planning')}
          danger
          loading={busy}
          onConfirm={onStepDown}
          onCancel={() => setAsk(null)}
        />
      </main>
    </div>
  );
}
