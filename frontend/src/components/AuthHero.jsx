import { Link } from 'react-router-dom';
import { tr } from '../i18n';
import emphasize from '../i18n/emphasize';
import TrustShell from './TrustShell';

const trustWord = (word) => (
  <em><TrustShell size="0.8em" aria-hidden="true" />{word}</em>
);

function LoginWords() {
  return (
    <>
      <h1>{tr('Connecting generations,')}<br />{emphasize(tr('building *trust.*'), trustWord)}</h1>
      <p>{tr('A safer place for elders and helpers to meet, talk, and grow trust at their own pace.')}</p>
    </>
  );
}

function RegisterWords() {
  return (
    <>
      <h1>{tr('Your community')}<br />{tr('is waiting for you.')}</h1>
      <ul>
        <li>{tr('Free to join, no credit card')}</li>
        <li>{tr('Phone and ID checks you can see')}</li>
        <li>{tr('Your data stays private')}</li>
      </ul>
    </>
  );
}

const PAGES = { login: LoginWords, register: RegisterWords };

export default function AuthHero({ page }) {
  return (
    <div className="auth-hero">
      <div className="auth-hero-frame">
        <div className="auth-hero-photo">
          <img
            src="/image3.jpg"
            alt={tr('A handshake between an elder and a younger person')}
            draggable="false"
          />
        </div>

        <Link to="/" className="auth-hero-brand">
          <img src="/tortoise-logo-alpha.png" alt="" className="auth-hero-mark" draggable="false" />
          <span className="auth-hero-name">{tr('Towinly')}</span>
          <span className="auth-hero-tagline">{tr('It takes two To Win.')}</span>
        </Link>

        <div className="auth-hero-words">
          {Object.entries(PAGES).map(([name, Words]) => (
            <div key={name} className="auth-hero-text" aria-hidden={name === page ? undefined : true}>
              <Words />
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
