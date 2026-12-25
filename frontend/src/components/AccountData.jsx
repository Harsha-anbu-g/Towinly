import { useRef, useState } from 'react';
import { flushSync } from 'react-dom';
import { Link, useNavigate } from 'react-router-dom';
import ConfirmDialog from './ConfirmDialog';
import { useAuth } from '../context/useAuth';
import { useToast } from '../context/useToast';
import { deleteMyAccount, exportMyData } from '../api/account';
import { downloadMyData, MY_DATA } from '../lib/myDataCopy';
import { tr } from '../i18n';

const DOUBLE_CLICK_MS = 500;

const ROW = { width: '100%', minHeight: '44px', fontSize: 'var(--text-sm)', marginBottom: '10px' };

/** Blocked people, a copy of my data, and deleting the account, for the signed-in person. */
export default function AccountData() {
  const { user, logout } = useAuth();
  const { toast } = useToast();
  const navigate = useNavigate();
  const [copying, setCopying] = useState(false);
  const [step, setStep] = useState(0);
  const [deleting, setDeleting] = useState(false);
  const askedAgainAt = useRef(0);
  const hasBoxes = user?.role === 'ELDER' || user?.role === 'BOTH';

  async function copyData() {
    setCopying(true);
    try {
      downloadMyData(await exportMyData());
      toast.success(MY_DATA.saved);
    } catch {
      toast.error(MY_DATA.failed);
    } finally {
      setCopying(false);
    }
  }

  function askAgain() {
    askedAgainAt.current = Date.now();
    setStep(2);
  }

  const isDoubleClick = () => Date.now() - askedAgainAt.current < DOUBLE_CLICK_MS;

  async function deleteAccount() {
    setDeleting(true);
    try {
      await deleteMyAccount();
      toast.info(tr('Your account has been deleted.'));
      flushSync(logout);
      navigate('/', { replace: true });
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not delete the account right now. Please try again.'));
      setStep(0);
      setDeleting(false);
    }
  }

  return (
    <>
      <Link to="/blocked" className="ghost-btn" style={{ ...ROW, display: 'flex', alignItems: 'center', justifyContent: 'center', boxSizing: 'border-box', textDecoration: 'none' }}>
        {tr('Blocked people')}
      </Link>
      <button type="button" className="ghost-btn" style={ROW} onClick={copyData} disabled={copying}>
        {copying ? tr('Working…') : tr('Send me a copy of my data')}
      </button>
      <button type="button" className="btn-text" style={{ ...ROW, marginBottom: 0, color: 'var(--danger-ink)' }} onClick={() => setStep(1)}>
        {tr('Delete my account')}
      </button>
      <ConfirmDialog
        open={step === 1}
        danger
        title={tr('Delete your account?')}
        message={[
          tr('This permanently removes your profile, friendships, messages, and requests. It cannot be undone.'),
          hasBoxes && tr('Your stories, letters and Sealed box go too.'),
        ].filter(Boolean).join(' ')}
        cancelLabel={tr('Keep my account')}
        confirmLabel={tr('Delete my account')}
        onConfirm={askAgain}
        onCancel={() => setStep(0)}
      />
      <ConfirmDialog
        open={step === 2}
        danger
        title={tr('Are you absolutely sure?')}
        message={tr('There is no way back after this.')}
        cancelLabel={tr('Keep my account')}
        confirmLabel={tr('Delete forever')}
        loading={deleting}
        onConfirm={() => { if (!isDoubleClick()) deleteAccount(); }}
        onCancel={() => { if (!isDoubleClick()) setStep(0); }}
      />
    </>
  );
}
