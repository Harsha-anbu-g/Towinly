import { useState } from 'react';
import { submitFeedback } from '../api/feedback';
import { Mail, Phone, MapPin, Briefcase, Code2, Camera, Globe, Star } from 'lucide-react';
import SiteBar from '../components/SiteBar';
import SiteFooter from '../components/SiteFooter';
import SmoothInput from '../components/SmoothInput';
import { tr } from '../i18n';
import emphasize from '../i18n/emphasize';

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

const RATINGS = [
  { key: 'ratingIdea', get label() { return tr('Idea'); } },
  { key: 'ratingUi', get label() { return tr('UI Design'); } },
  { key: 'ratingTheme', get label() { return tr('Theme'); } },
  { key: 'ratingSecurity', get label() { return tr('Security'); } },
  { key: 'ratingEaseOfUse', get label() { return tr('Ease of Use'); } },
  { key: 'ratingPerformance', get label() { return tr('Performance'); } },
  { key: 'ratingOverall', get label() { return tr('Overall'); } },
];

const CONTACTS = [
  { icon: Mail, label: 'agharsha.anbu@gmail.com', href: 'mailto:agharsha.anbu@gmail.com' },
  { icon: Phone, label: '+1 438-535-5782 (WhatsApp)', href: 'https://wa.me/14385355782' },
  { icon: MapPin, get label() { return tr('Canada'); }, href: null },
  { icon: Briefcase, get label() { return tr('LinkedIn: harsha-anbu-gowri'); }, href: 'https://www.linkedin.com/in/harsha-anbu-gowri/' },
  { icon: Code2, get label() { return tr('GitHub: Harsha-anbu-g'); }, href: 'https://github.com/Harsha-anbu-g' },
  { icon: Camera, get label() { return tr('Instagram: harsha._.ag'); }, href: 'https://www.instagram.com/harsha._.ag' },
];

function StarRating({ label, value, onChange }) {
  const [hovered, setHovered] = useState(0);
  return (
    <div role="group" aria-label={label} style={{ display: 'flex' }}>
      {[1, 2, 3, 4, 5].map(n => {
        const filled = n <= (hovered || value);
        return (
          <button
            key={n}
            type="button"
            aria-label={n === 1 ? tr('1 star') : tr('{n} stars', { n })}
            aria-pressed={n <= value}
            onMouseEnter={() => setHovered(n)}
            onMouseLeave={() => setHovered(0)}
            onClick={() => onChange(value === n ? 0 : n)}
            style={{ background: 'none', border: 'none', padding: '12px 4px', cursor: 'pointer', display: 'flex' }}
          >
            <Star
              size={20}
              fill={filled ? 'var(--blue)' : 'none'}
              color={filled ? 'var(--blue)' : 'var(--idle-grey)'}
              aria-hidden="true"
              style={{ transition: 'color 0.1s' }}
            />
          </button>
        );
      })}
    </div>
  );
}

export default function Feedback() {
  const [form, setForm] = useState({ name: '', email: '', phone: '', message: '' });
  const [ratings, setRatings] = useState({});
  const [loading, setLoading] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [error, setError] = useState('');

  const setRating = (key, val) => setRatings(r => ({ ...r, [key]: val || null }));

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!form.message.trim()) { setError(tr('Please write a message before submitting.')); return; }
    setError('');
    setLoading(true);
    try {
      await submitFeedback({
        name: form.name.trim() || null,
        email: form.email.trim() || null,
        phone: form.phone.trim() || null,
        message: form.message.trim(),
        ...Object.fromEntries(RATINGS.map(({ key }) => [key, ratings[key] || null])),
      });
      setSubmitted(true);
    } catch {
      setError(tr('Something went wrong. Please try again.'));
    } finally {
      setLoading(false);
    }
  };

  const inputStyle = {
    width: '100%', padding: '10px 14px', borderRadius: '10px',
    border: '1px solid var(--border)', fontSize: '16px', fontFamily: SFText,
    color: 'var(--ink)', background: 'var(--surface-pearl)', boxSizing: 'border-box',
  };

  const labelStyle = {
    display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
    color: 'var(--ink)', marginBottom: '6px', fontFamily: SFText,
  };

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <style>{`
        .fb-shell { display: grid; grid-template-columns: minmax(0, 1fr) 340px; gap: 20px; align-items: start; }
        .fb-left { position: sticky; top: 84px; display: flex; flex-direction: column; gap: 16px; }
        .fb-card { background: var(--canvas); border-radius: 18px; border: 1px solid var(--border); padding: 28px 28px; }
        .fb-portfolio { transition: border-color 150ms ease-out; }
        .fb-portfolio:hover { border-color: var(--trust-gold); }
        .fb-3col { display: grid; gap: 14px; }
        .fb-ratings { display: grid; gap: 10px; }
        @media (min-width: 1025px) and (max-width: 1199px) {
          .fb-shell { grid-template-columns: minmax(0, 1fr); }
          .fb-left { position: static; }
        }
        @media (min-width: 1200px) {
          .fb-shell { grid-template-columns: minmax(0, 1fr) 320px; }
          .fb-3col { grid-template-columns: repeat(3, minmax(0, 1fr)); }
        }
        @media (max-width: 860px) {
          .fb-shell { grid-template-columns: minmax(0, 1fr); }
          .fb-left { position: static; }
        }
        @media (max-width: 480px) {
          .fb-card { padding: 20px 18px; }
        }
      `}</style>

      <SiteBar quiet />

      <main className="page">
      <h1 className="page-title">{tr('Share Your Feedback')}</h1>
      <p className="page-lead">{tr('All fields are optional except your message.')}</p>
      <div className="fb-shell">

        {/* ── LEFT: Feedback form ── */}
        <div>
          {submitted ? (
            <div className="fb-card empty" style={{ textAlign: 'center', padding: '64px 36px' }}>
              <h2 style={{ fontFamily: SF, fontSize: 'var(--text-xl)', fontWeight: 600, color: 'var(--ink)', margin: '0 0 10px' }}>
                {tr('Thank you')}
              </h2>
              <p style={{ fontFamily: SFText, fontSize: '16px', color: 'var(--ink-3)', margin: 0 }}>
                {tr('Your feedback means a lot. It genuinely helps make Towinly better.')}
              </p>
            </div>
          ) : (
            <div className="fb-card">
              {error && (
                <div role="alert" style={{
                  background: 'var(--red-tint)', border: '1px solid var(--red-line)', borderRadius: '10px',
                  padding: '12px 16px', fontSize: 'var(--text-sm)', color: 'var(--red-error)',
                  marginBottom: '20px', fontFamily: SFText,
                }}>
                  {error}
                </div>
              )}
              <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '20px' }}>
                <div className="fb-3col">
                  <div>
                    <label htmlFor="fb-name" style={labelStyle}>{emphasize(tr('Name *(optional)*'), (part) => <span style={{ color: 'var(--ink-4)', fontWeight: 400 }}>{part}</span>)}</label>
                    <SmoothInput id="fb-name" style={inputStyle} value={form.name}
                      onChange={e => setForm(f => ({ ...f, name: e.target.value }))} placeholder={tr('Your name')} />
                  </div>
                  <div>
                    <label htmlFor="fb-email" style={labelStyle}>{emphasize(tr('Email *(optional)*'), (part) => <span style={{ color: 'var(--ink-4)', fontWeight: 400 }}>{part}</span>)}</label>
                    <SmoothInput id="fb-email" type="email" style={inputStyle} value={form.email}
                      onChange={e => setForm(f => ({ ...f, email: e.target.value }))} placeholder="you@example.com" />
                  </div>
                  <div>
                    <label htmlFor="fb-phone" style={labelStyle}>{emphasize(tr('Phone *(optional)*'), (part) => <span style={{ color: 'var(--ink-4)', fontWeight: 400 }}>{part}</span>)}</label>
                    <SmoothInput id="fb-phone" type="tel" style={inputStyle} value={form.phone}
                      onChange={e => setForm(f => ({ ...f, phone: e.target.value }))} placeholder="+1 000-000-0000" />
                  </div>
                </div>
                <div style={{ height: '1px', background: 'var(--border)' }} />
                <div>
                  <label htmlFor="fb-message" style={labelStyle}>{tr('Message')}{' '}<span style={{ color: 'var(--red-error)' }}>*</span></label>
                  <p style={{ fontFamily: SFText, fontSize: 'var(--text-xs)', color: 'var(--ink-3)', margin: '0 0 8px', lineHeight: 1.5 }}>
                    {emphasize(tr("Be honest. Include *at least one thing you didn't like*. That's where the real value is."), (part) => <strong style={{ color: 'var(--ink)' }}>{part}</strong>)}
                  </p>
                  <textarea id="fb-message" required rows={7} style={{ ...inputStyle, resize: 'vertical' }}
                    value={form.message}
                    onChange={e => setForm(f => ({ ...f, message: e.target.value }))}
                    placeholder={tr("What did you think? What worked, what didn't?\nBe honest. One thing you didn't like is more valuable than ten compliments.")}
                  />
                </div>
                <div style={{ height: '1px', background: 'var(--border)' }} />
                <div>
                  <p style={{ ...labelStyle, marginBottom: '14px' }}>
                    {emphasize(tr('Rate the app *(optional)*'), (part) => <span style={{ color: 'var(--ink-4)', fontWeight: 400 }}>{part}</span>)}
                  </p>
                  <div className="fb-ratings">
                    {RATINGS.map(({ key, label }) => (
                      <div key={key} style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: '8px' }}>
                        <span style={{ fontFamily: SFText, fontSize: 'var(--text-sm)', color: 'var(--ink)' }}>{label}</span>
                        <StarRating label={label} value={ratings[key] || 0} onChange={val => setRating(key, val)} />
                      </div>
                    ))}
                  </div>
                </div>
                <button type="submit" disabled={loading} className="btn-cap" style={{
                  width: '100%', height: '48px',
                  background: loading ? 'var(--blue-mid)' : 'var(--blue)',
                  color: '#fff', border: 'none', borderRadius: '9999px',
                  fontSize: '16px', fontWeight: 600,
                  cursor: loading ? 'not-allowed' : 'pointer',
                  fontFamily: SFText, transition: 'background 0.15s',
                }}>
                  {loading ? tr('Submitting…') : tr('Submit Feedback')}
                </button>
              </form>
            </div>
          )}
        </div>

        {/* ── RIGHT: Creator info (sticky) ── */}
        <div className="fb-left">
          <div className="fb-card">
            {/* Creator photo (supplied 2026-07-06 — the asset is canonical, never redraw) */}
            <div style={{ display: 'flex', alignItems: 'center', gap: '14px', marginBottom: '16px' }}>
              <img
                src="/founder.jpg"
                alt={tr('Portrait of Harshavardhan')}
                width="52"
                height="52"
                loading="lazy"
                decoding="async"
                style={{
                  width: 52, height: 52, borderRadius: '50%', objectFit: 'cover',
                  border: '1px solid var(--border)', flexShrink: 0,
                }}
              />
              <div>
                <h2 style={{ fontFamily: SF, fontSize: '17px', fontWeight: 600, color: 'var(--ink)', margin: 0 }}>
                  {tr('Harshavardhan Anbuchezhian Gowri')}
                </h2>
                <p style={{ fontFamily: SFText, fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: 0 }}>{tr('Harsha')}</p>
              </div>
            </div>

            <p style={{ fontFamily: SFText, fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', fontWeight: 600, margin: '0 0 2px' }}>
              {tr('Full-Stack Engineer · Aspiring Entrepreneur · AI-Driven Developer')}
            </p>
            <p style={{ fontFamily: SFText, fontSize: 'var(--text-xs)', color: 'var(--ink-3)', margin: '0 0 16px' }}>
              {tr("Master's in Applied Computer Science · Concordia University")}
            </p>

            <div style={{ height: '1px', background: 'var(--border)', margin: '0 0 16px' }} />

            <p style={{ fontFamily: SFText, fontSize: 'var(--text-sm)', color: 'var(--ink)', fontWeight: 600, margin: '0 0 6px', lineHeight: 1.5 }}>
              {tr("This isn't a university project. Towinly is my future startup.")}
            </p>
            <p style={{ fontFamily: SFText, fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '0 0 20px', lineHeight: 1.6 }}>
              {tr("I'm building something real, and your feedback is what shapes it. Love the idea? Want to connect? Let's talk.")}
            </p>

            <div style={{ display: 'flex', flexDirection: 'column' }}>
              {CONTACTS.map(({ icon: Icon, label, href }) => (
                <div key={label} style={{ display: 'flex', alignItems: 'center', gap: '10px', minHeight: '44px' }}>
                  <Icon size={15} color="var(--blue)" style={{ flexShrink: 0 }} />
                  {href ? (
                    <a href={href} target="_blank" rel="noopener noreferrer"
                      style={{ fontFamily: SFText, fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', textDecoration: 'none', display: 'inline-flex', alignItems: 'center', minHeight: '44px' }}>
                      {label}
                    </a>
                  ) : (
                    <span style={{ fontFamily: SFText, fontSize: 'var(--text-sm)', color: 'var(--ink-3)' }}>{label}</span>
                  )}
                </div>
              ))}
            </div>
          </div>

          {/* Portfolio link */}
          <a
            className="fb-card fb-portfolio"
            href="https://harshavardhanag.com/"
            target="_blank" rel="noopener noreferrer"
            style={{
              display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: '12px',
              padding: '18px 24px', textDecoration: 'none', cursor: 'pointer',
            }}
          >
            <div>
              <p style={{ fontFamily: SFText, fontSize: 'var(--text-xs)', color: 'var(--ink-3)', margin: '0 0 2px' }}>{tr('Want to know more?')}</p>
              <p style={{ fontFamily: SF, fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--trust-gold)', margin: 0, textDecoration: 'underline', textUnderlineOffset: '3px' }}>{tr('Visit my portfolio')}</p>
            </div>
            <span
              style={{
                display: 'flex', alignItems: 'center', gap: '6px',
                background: 'var(--trust-gold)', color: 'var(--canvas)', padding: '9px 16px',
                borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600,
                fontFamily: SFText,
              }}
            >
              <Globe size={13} />
              {tr('My Portfolio')}
            </span>
          </a>
        </div>

      </div>
      </main>
      <SiteFooter />
    </div>
  );
}
