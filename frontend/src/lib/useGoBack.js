import { useNavigate } from 'react-router-dom';
import { askBeforeLeaving } from './leaveQuestion';

/** Go back one page inside Towinly, or to the given page when this tab was opened here. */
export function useGoBack(fallback) {
  const navigate = useNavigate();
  return () => {
    if (window.history.state?.idx > 0) navigate(-1);
    else askBeforeLeaving(() => navigate(fallback, { replace: true }));
  };
}
