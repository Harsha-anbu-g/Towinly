import { Component } from 'react';
import { tr } from '../i18n';

// Pages load on demand (App.jsx). If a page's file fails to arrive, most often
// an open tab asking for a file that an update replaced, show a plain way out
// instead of a blank white screen. Reload fetches the current files.
export default class PageLoadBoundary extends Component {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  render() {
    if (!this.state.failed) return this.props.children;
    return (
      <main style={{ maxWidth: '480px', margin: '0 auto', padding: '64px 24px', textAlign: 'center' }}>
        <p style={{ fontSize: '18px', color: 'var(--ink)', margin: '0 0 16px' }}>
          {tr("This page didn't load.")}
        </p>
        <button type="button" className="btn-primary" onClick={() => window.location.reload()} style={{ padding: '10px 24px' }}>
          {tr('Reload')}
        </button>
      </main>
    );
  }
}
