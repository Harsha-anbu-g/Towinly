import { useEffect, useId, useState, useRef } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Star as StarIcon } from 'lucide-react';
import { useAuth } from '../context/useAuth';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import AccountData from '../components/AccountData';
import TownSwitch from '../components/TownSwitch';
import Avatar from '../components/ui/Avatar';
import TrustBadge from '../components/TrustBadge';
import TrustShell from '../components/TrustShell';
import BlurFade from '../components/magic/BlurFade';
import ConfirmDialog from '../components/ConfirmDialog';
import LeaveDialog from '../components/LeaveDialog';
import {
  listMyReviews,
  getMyProfile,
  savePhoneNumber,
  findLocation,
  saveProfileLocation,
  uploadProfilePhoto,
  saveElderProfile,
  saveHelperProfile,
} from '../api/profile';
import { listEmergencyContacts, addEmergencyContact, deleteEmergencyContact } from '../api/emergency';
import { submitIdentityDocument } from '../api/auth';
import LoadFailed from '../components/LoadFailed';
import SmoothInput from '../components/SmoothInput';
import TagInput from '../components/TagInput';
import { askBeforeLeaving } from '../lib/leaveQuestion';
import { withTyped } from '../lib/tags';
import { isTooBig, tooBigMessage } from '../lib/uploads';
import { isAlertDays } from '../lib/alertDays';
import { parseServerDate } from '../lib/utils';
import { dateLocale, tr } from '../i18n';
import Spoken from '../components/Spoken';

const MUTED = 'var(--ink-4)';
const BORDER = 'var(--border)';

const STAR_GOLD = 'var(--star-gold)';

function computeAge(dobStr) {
  if (!dobStr) return null;
  const dob = new Date(`${dobStr.slice(0, 10)}T00:00:00`);
  const now = new Date();
  const dayNumber = (d) => Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / (1000 * 60 * 60 * 24);
  const totalDays = dayNumber(now) - dayNumber(dob);
  let years = now.getFullYear() - dob.getFullYear();
  let months = now.getMonth() - dob.getMonth();
  let days = now.getDate() - dob.getDate();
  if (days < 0) { months -= 1; days += new Date(now.getFullYear(), now.getMonth(), 0).getDate(); }
  if (months < 0) { years -= 1; months += 12; }
  return { totalDays, years, months, days };
}

function Stars({ rating }) {
  return (
    <span className="star-lit" style={{ letterSpacing: '-2px', fontSize: '16px' }}>
      {'★'.repeat(rating)}{'☆'.repeat(5 - rating)}
    </span>
  );
}

const YOUNGEST = 18;
const OLDEST = 150;
const OLDEST_HELPER = 80;

const Divider = () => (
  <div style={{ height: '1px', background: 'var(--border)', margin: '4px 0' }} />
);

const FIELD_LABEL_STYLE = { display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink-slate)', marginBottom: '6px' };

// Pass children as a function `(id) => <input id={id} … />` so the label is
// tied to its field (useId keeps every row unique). Plain children mean the row
// shows a read-only value, so the heading renders as a span (no field to label).
function FieldRow({ label, children }) {
  const id = useId();
  const hasField = typeof children === 'function';
  return (
    <div style={{ padding: '14px 0' }}>
      {hasField ? (
        <label htmlFor={id} style={FIELD_LABEL_STYLE}>{label}</label>
      ) : (
        <span style={FIELD_LABEL_STYLE}>{label}</span>
      )}
      {hasField ? children(id) : children}
    </div>
  );
}

export default function ProfileEdit() {
  const { user } = useAuth();
  const isElder = user?.role === 'ELDER' || user?.role === 'BOTH';
  const navigate = useNavigate();

  const [form, setForm] = useState({
    name: '', age: '', bio: '',
    interests: [], languages: [], lookingFor: 'BOTH',
    skillsOffered: [],
    hobbies: [], occupation: '', gender: '', facebookUrl: '', instagramUrl: '', dateOfBirth: '',
  });
  const [halfTyped, setHalfTyped] = useState({});
  const savedForm = useRef(null);
  const hasUnsavedProfile = () => savedForm.current !== null && (JSON.stringify(form) !== savedForm.current
    || Object.values(halfTyped).some(word => word.trim()));
  const [saving, setSaving] = useState(false);
  const [msg, setMsg] = useState('');
  const [reviews, setReviews] = useState([]);
  const [reviewsFailed, setReviewsFailed] = useState(false);
  const photoInput = useRef(null);
  const [profileData, setProfileData] = useState(null);
  const [profileState, setProfileState] = useState('loading');
  const [emContacts, setEmContacts] = useState([]);
  const [emLoadState, setEmLoadState] = useState('loading');
  const [emShowAdd, setEmShowAdd] = useState(false);
  const [emForm, setEmForm] = useState({ name: '', phone: '', relationship: '', inactivityDays: 5 });
  const [emAdding, setEmAdding] = useState(false);
  const [emMsg, setEmMsg] = useState('');
  const [emPendingRemove, setEmPendingRemove] = useState(null);
  const [emRemoving, setEmRemoving] = useState(false);

  const [editingPhone, setEditingPhone] = useState(false);
  const [newPhone, setNewPhone] = useState('');
  const [phoneMsg, setPhoneMsg] = useState('');
  const [savingPhone, setSavingPhone] = useState(false);
  const [idFile, setIdFile] = useState(null);
  const [uploadingId, setUploadingId] = useState(false);
  const [idMsg, setIdMsg] = useState('');
  const [photoFile, setPhotoFile] = useState(null);
  const [uploadingPhoto, setUploadingPhoto] = useState(false);
  const [photoMsg, setPhotoMsg] = useState('');
  const [localPhotoPreview, setLocalPhotoPreview] = useState(null);

  const [locationQuery, setLocationQuery] = useState('');
  const [savingLocation, setSavingLocation] = useState(false);
  const [locationMsg, setLocationMsg] = useState('');
  const [locationSaved, setLocationSaved] = useState(false);

  const hasSomethingUnsaved = () => hasUnsavedProfile() || Boolean(photoFile || idFile)
    || (editingPhone && newPhone.trim() !== (profileData?.phone || ''))
    || (locationQuery.trim() !== '' && locationQuery.trim() !== (profileData?.city || ''))
    || (emShowAdd && Boolean(emForm.name.trim() || emForm.phone.trim() || emForm.relationship.trim()));

  useEffect(() => {
    return () => { if (localPhotoPreview) URL.revokeObjectURL(localPhotoPreview); };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const loadEmContacts = () => listEmergencyContacts()
    .then(rows => { setEmContacts(rows); setEmLoadState('ready'); })
    .catch(() => setEmLoadState('failed'));

  const loadReviews = () => listMyReviews()
    .then(rows => { setReviews(rows); setReviewsFailed(false); })
    .catch(() => setReviewsFailed(true));

  const loadProfile = () => getMyProfile()
    .then(p => {
      setProfileData(p);
      if (p.city) setLocationQuery(p.city);
      const loaded = {
        name: p.name || '',
        age: String(p.age || ''),
        bio: p.bio || '',
        interests: p.interests || [],
        languages: p.languages || [],
        lookingFor: p.lookingFor || 'BOTH',
        skillsOffered: p.skillsOffered || [],
        hobbies: p.hobbies || [],
        occupation: p.occupation || '',
        gender: p.gender || '',
        facebookUrl: p.facebookUrl || '',
        instagramUrl: p.instagramUrl || '',
        dateOfBirth: p.dateOfBirth || '',
      };
      savedForm.current = JSON.stringify(loaded);
      setForm(loaded);
      setProfileState('ready');
    })
    .catch(() => setProfileState('failed'));

  useEffect(() => {
    loadReviews();
    if (isElder) loadEmContacts();
    loadProfile();
  // Mount-only load; isElder comes from the signed JWT and cannot change
  // without a login round-trip that remounts the page.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const f = (key) => ({
    value: form[key],
    onChange: e => setForm(p => ({ ...p, [key]: e.target.value })),
    className: 'field',
  });
  const tagBox = (key) => ({
    value: form[key],
    onChange: tags => setForm(p => ({ ...p, [key]: tags })),
    draft: halfTyped[key],
    onDraft: word => setHalfTyped(p => ({ ...p, [key]: word })),
  });
  async function savePhone() {
    const phone = newPhone.trim();
    if (!phone) { setPhoneMsg(tr('Please check the phone number.')); return; }
    setSavingPhone(true); setPhoneMsg('');
    try {
      await savePhoneNumber({ phone });
      setProfileData(p => ({ ...p, phone, phoneVerified: false }));
      setEditingPhone(false);
      getMyProfile().then(setProfileData).catch(() => {});
    } catch (err) {
      setPhoneMsg(err?.response?.data?.message || tr('Could not save the phone number. Please try again.'));
    } finally { setSavingPhone(false); }
  }

  // Turn a typed town/postcode into coordinates (backend Nominatim) and save them,
  // so the user appears in "near me" results without needing GPS.
  async function saveLocation() {
    const q = locationQuery.trim();
    if (!q) { setLocationMsg(tr("Your town can't be removed here, only changed.")); return; }
    setSavingLocation(true); setLocationMsg(''); setLocationSaved(false);
    try {
      const data = await findLocation(q);
      await saveProfileLocation(data);
      const resolved = data.city || q;
      setProfileData(p => ({ ...(p || {}), city: resolved }));
      setLocationQuery(resolved);
      setLocationSaved(true);
      setTimeout(() => setLocationSaved(false), 2000);
    } catch (err) {
      setLocationMsg(err?.response?.status === 404
        ? tr("We couldn't find that place. Try a postcode.")
        : tr('Could not save location. Please try again.'));
    } finally {
      setSavingLocation(false);
    }
  }

  async function uploadId() {
    if (!idFile) return;
    setUploadingId(true);
    const fd = new FormData(); fd.append('file', idFile);
    try { await submitIdentityDocument(fd); setIdMsg(tr('ID uploaded. Verification pending review.')); setIdFile(null); setProfileData(p => ({ ...p, verificationStatus: 'PENDING' })); }
    catch (err) { setIdMsg(err?.response?.data?.message || tr('Upload failed.')); }
    finally { setUploadingId(false); }
  }

  function handleIdSelect(e) {
    const file = e.target.files[0];
    if (!file) return;
    if (isTooBig(file)) { setIdFile(null); setIdMsg(tooBigMessage()); return; }
    setIdMsg('');
    setIdFile(file);
  }

  function handlePhotoSelect(e) {
    const file = e.target.files[0];
    if (!file) return;
    // Stop it here rather than let the server answer 500 with nothing readable.
    if (isTooBig(file)) {
      if (localPhotoPreview) URL.revokeObjectURL(localPhotoPreview);
      setLocalPhotoPreview(null); setPhotoFile(null); setPhotoMsg(tooBigMessage());
      return;
    }
    if (localPhotoPreview) URL.revokeObjectURL(localPhotoPreview);
    setLocalPhotoPreview(URL.createObjectURL(file));
    setPhotoFile(file);
    setPhotoMsg('');
  }

  async function uploadPhoto() {
    if (!photoFile) return;
    setUploadingPhoto(true);
    const data = new FormData(); data.append('file', photoFile);
    try {
      const r = await uploadProfilePhoto(data);
      setProfileData(p => ({ ...p, photoUrl: r.photoUrl }));
      // Keep localPhotoPreview showing — it's the same bytes as the S3 file,
      // so the avatar stays instant without waiting for the S3 round-trip.
      setPhotoMsg(tr('Photo updated.')); setPhotoFile(null);
    } catch (err) {
      if (localPhotoPreview) { URL.revokeObjectURL(localPhotoPreview); setLocalPhotoPreview(null); }
      setPhotoMsg(err?.response?.data?.message || tr('Upload failed.'));
    }
    finally { setUploadingPhoto(false); }
  }

  const emF = (key) => ({ value: emForm[key], onChange: e => setEmForm(p => ({ ...p, [key]: e.target.value })) });

  async function addEmContact(e) {
    e.preventDefault();
    if (!isAlertDays(emForm.inactivityDays)) { setEmMsg(tr('Enter between 1 and 30 days.')); return; }
    setEmAdding(true); setEmMsg('');
    try {
      await addEmergencyContact({ ...emForm, inactivityDays: Number(emForm.inactivityDays) });
      await loadEmContacts();
      setEmForm({ name: '', phone: '', relationship: '', inactivityDays: 5 });
      setEmShowAdd(false);
      setEmMsg(tr('Contact added.'));
    } catch (err) {
      setEmMsg(err?.response?.data?.message || tr('Could not add contact.'));
    } finally { setEmAdding(false); }
  }

  async function removeEmContact(id) {
    setEmRemoving(true); setEmMsg('');
    try {
      await deleteEmergencyContact(id);
      setEmContacts(prev => prev.filter(c => c.id !== id));
      setEmPendingRemove(null);
    } catch {
      setEmMsg(tr('Could not remove contact. Please try again.'));
    } finally { setEmRemoving(false); }
  }

  function profileRefusal(mine, age) {
    if (!mine.dateOfBirth && JSON.parse(savedForm.current).dateOfBirth) {
      return tr("Your date of birth can't be removed here, only changed.");
    }
    if (!mine.dateOfBirth && !String(mine.age).trim()) return tr('Please add your age or your date of birth.');
    if (!(age >= YOUNGEST)) return tr('Towinly is for people aged 18 and over.');
    if (user?.role === 'HELPER' && age > OLDEST_HELPER) return tr('Please use 80 or less.');
    if (age > OLDEST) return tr('Please check your age.');
    return '';
  }

  async function save(e) {
    e.preventDefault(); setSaving(true); setMsg('');
    const mine = { ...form };
    Object.entries(halfTyped).forEach(([key, word]) => { mine[key] = withTyped(form[key], word); });
    setForm(mine);
    setHalfTyped({});
    const computedAge = mine.dateOfBirth
      ? (computeAge(mine.dateOfBirth)?.years ?? Number(mine.age))
      : Number(mine.age);
    const refusal = profileRefusal(mine, computedAge);
    if (refusal) { setMsg(refusal); setSaving(false); return; }
    try {
      if (isElder) {
        await saveElderProfile({
          name: mine.name, age: computedAge, bio: mine.bio,
          interests: mine.interests, languages: mine.languages, lookingFor: mine.lookingFor,
          facebookUrl: mine.facebookUrl || null,
          instagramUrl: mine.instagramUrl || null,
          occupation: mine.occupation || null,
          gender: mine.gender || null,
          dateOfBirth: mine.dateOfBirth || null,
        });
      } else {
        await saveHelperProfile({
          name: mine.name, age: computedAge, bio: mine.bio,
          skillsOffered: mine.skillsOffered, languages: mine.languages,
          hobbies: mine.hobbies,
          occupation: mine.occupation,
          gender: mine.gender || null,
          facebookUrl: mine.facebookUrl,
          instagramUrl: mine.instagramUrl,
          dateOfBirth: mine.dateOfBirth || null,
        });
      }
      savedForm.current = JSON.stringify(mine);
      setMsg(tr('Profile saved.'));
    } catch (err) { setMsg(err?.response?.data?.message || tr('Failed to save. Try again.')); }
    finally { setSaving(false); }
  }

  const idRejected = profileData?.verificationStatus === 'REJECTED';

  // One badge, no points: phone and ID together earn ONE point (the
  // "Verify yourself" group in TrustScoreService), so a per-item number lied.
  const verBadge = (ok) => ok
    ? (
      <span style={{ display: 'inline-flex', alignItems: 'center', gap: '4px', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--green-deep)', whiteSpace: 'nowrap' }}>
        <svg aria-hidden width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round"><polyline points="20 6 9 17 4 12" /></svg>
        {tr('Verified')}
      </span>
    )
    : null;

  const card = {
    background: 'var(--canvas)',
    borderRadius: '18px',
    border: '1px solid var(--border)',
    padding: '28px 28px',
    marginBottom: '0',
  };

  const sectionHeader = (title) => (
    <h2 style={{ fontSize: 'var(--text-lg)', margin: '0 0 16px' }}>
      {title}
    </h2>
  );

  if (profileState !== 'ready') {
    return (
      <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
        <NavBar />
        <main className="page">
          {profileState === 'failed'
            ? <LoadFailed onRetry={() => { setProfileState('loading'); loadProfile(); }} />
            : <p style={{ color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>}
        </main>
      </div>
    );
  }

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <NavBar />

      <div className="page" style={{ paddingBottom: '64px' }}>

        {/* Identity */}
        <BlurFade delay={1}>
          <section className="pe-card" style={{ ...card, marginBottom: '20px' }}>
            <div className="pe-idhead" style={{ display: 'flex', gap: '20px', alignItems: 'center', flexWrap: 'wrap' }}>
              <Avatar name={form.name} photoUrl={localPhotoPreview || profileData?.photoUrl} size={84} />
              <div style={{ minWidth: 0, flex: 1 }}>
                <h1 style={{ fontSize: 'var(--text-xl)', lineHeight: 1.2, margin: 0, overflowWrap: 'anywhere' }}>
                  {form.name || tr('Your Name')}
                </h1>
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '6px 0 0' }}>
                  {[user?.role === 'FAMILY' ? tr('Family') : isElder ? tr('Elder') : tr('Helper'), profileData?.username && `@${profileData.username}`].filter(Boolean).join(' · ')}
                </p>
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap', marginTop: '12px' }}>
                  <input type="file" accept="image/*" id="photo-upload" onChange={handlePhotoSelect}
                    ref={photoInput} aria-label={tr('Change photo')} style={{ display: 'none' }} />
                  <button type="button" onClick={() => photoInput.current.click()} className="ghost-btn"
                    style={{ fontSize: 'var(--text-sm)', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', minHeight: '44px', boxSizing: 'border-box', textAlign: 'center' }}>
                    {photoFile ? photoFile.name.slice(0, 14) + '…' : tr('Change photo')}
                  </button>
                  {photoFile && (
                    <button onClick={uploadPhoto} disabled={uploadingPhoto} className="primary-btn"
                      style={{ fontSize: 'var(--text-sm)', minHeight: '44px' }}>
                      {uploadingPhoto ? tr('Uploading…') : tr('Upload')}
                    </button>
                  )}
                  {photoMsg && <p role="status" style={{ fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', margin: 0 }}>{photoMsg}</p>}
                </div>
              </div>
              {profileData && (profileData.trustScore != null || profileData.trustTier) && (
                <Link to={`/trust/${user?.userId}`} className="pe-idtrust trust-link" style={{ display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap' }}>
                  <span style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
                    <TrustShell size={16} color="var(--trust-gold)" aria-hidden="true" />
                    {profileData.trustScore ?? 0}{' '}{profileData.trustScore === 1 ? tr('point') : tr('points')}
                  </span>
                  <TrustBadge tier={profileData.trustTier} />
                  <span className="sr-only">{tr('See how it was earned')}</span>
                </Link>
              )}
            </div>
          </section>
        </BlurFade>

        <div className="profile-edit-grid">

          {/* LEFT: Personal info form */}
          <div style={{ display: 'flex', flexDirection: 'column', gap: '20px' }}>
            <BlurFade delay={2}>
              <div className="pe-card" style={card}>
                {sectionHeader(tr('Personal Information'))}
                <Divider />
                <form onSubmit={save} style={{ display: 'flex', flexDirection: 'column' }}>
                  <FieldRow label={tr('Full Name')}>
                    {id => <SmoothInput id={id} {...f('name')} placeholder={tr('Your name')} required style={{ width: '100%', boxSizing: 'border-box' }} />}
                  </FieldRow>
                  <Divider />
                  {!form.dateOfBirth && (
                    <>
                      <FieldRow label={tr('Age')}>
                        {id => (
                          <SmoothInput id={id} {...f('age')} type="number"
                            placeholder={tr('Your age')}
                            min={1} max={150}
                            style={{ width: '100%', boxSizing: 'border-box' }} />
                        )}
                      </FieldRow>
                      <Divider />
                    </>
                  )}
                  <FieldRow label={tr('Bio')}>
                    {id => <textarea id={id} {...f('bio')} rows={3}
                      style={{ resize: 'vertical' }}
                      placeholder={tr('Tell us a bit about yourself...')} />}
                  </FieldRow>
                  <Divider />
                  <FieldRow label={tr('Languages')}>
                    {id => (
                      <TagInput
                        id={id}
                        {...tagBox('languages')}
                        placeholder={tr('Type a language, press Enter…')}
                        style={{ width: '100%', boxSizing: 'border-box' }}
                      />
                    )}
                  </FieldRow>

                  {isElder && (
                    <>
                      <Divider />
                      <FieldRow label={tr('Interests')}>
                        {id => (
                          <TagInput
                            id={id}
                            {...tagBox('interests')}
                            placeholder={tr('Type an interest, press Enter…')}
                            style={{ width: '100%', boxSizing: 'border-box' }}
                          />
                        )}
                      </FieldRow>
                      <Divider />
                      <FieldRow label={tr('Looking For')}>
                        {id => (
                          <select id={id} {...f('lookingFor')} className="field" style={{ width: '100%', boxSizing: 'border-box' }}>
                            <option value="FRIENDSHIP">{tr('Friendship')}</option>
                            <option value="HELP">{tr('Help')}</option>
                            <option value="BOTH">{tr('Both')}</option>
                          </select>
                        )}
                      </FieldRow>
                    </>
                  )}

                  {!isElder && (
                    <>
                      <Divider />
                      <FieldRow label={tr('Hobbies')}>
                        {id => (
                          <TagInput
                            id={id}
                            {...tagBox('hobbies')}
                            placeholder={tr('Type a hobby, press Enter…')}
                            style={{ width: '100%', boxSizing: 'border-box' }}
                          />
                        )}
                      </FieldRow>
                      <Divider />
                      <FieldRow label={tr('Skills Offered')}>
                        {id => (
                          <TagInput
                            id={id}
                            {...tagBox('skillsOffered')}
                            placeholder={tr('Type a skill, press Enter…')}
                            style={{ width: '100%', boxSizing: 'border-box' }}
                          />
                        )}
                      </FieldRow>
                    </>
                  )}

                  {/* Shared fields — all roles */}
                  <Divider />
                  <FieldRow label={tr('Date of Birth')}>
                    {id => <SmoothInput id={id} {...f('dateOfBirth')} type="date" style={{ width: '100%', boxSizing: 'border-box' }} />}
                  </FieldRow>
                  <Divider />
                  <FieldRow label={tr('Occupation')}>
                    {id => <SmoothInput id={id} {...f('occupation')} placeholder={tr('e.g. Retired teacher, Artist')} style={{ width: '100%', boxSizing: 'border-box' }} />}
                  </FieldRow>
                  <Divider />
                  <FieldRow label={tr('Sex')}>
                    {id => (
                      <select id={id} {...f('gender')} className="field" style={{ width: '100%', boxSizing: 'border-box' }}>
                        <option value="">{tr('Select…')}</option>
                        <option value="MALE">{tr('Male')}</option>
                        <option value="FEMALE">{tr('Female')}</option>
                        <option value="OTHER">{tr('Other')}</option>
                      </select>
                    )}
                  </FieldRow>
                  <Divider />
                  <FieldRow label={tr('Facebook URL')}>
                    {id => <SmoothInput id={id} {...f('facebookUrl')} placeholder="https://facebook.com/yourname" style={{ width: '100%', boxSizing: 'border-box' }} />}
                  </FieldRow>
                  <Divider />
                  <FieldRow label={tr('Instagram URL')}>
                    {id => <SmoothInput id={id} {...f('instagramUrl')} placeholder="https://instagram.com/yourname" style={{ width: '100%', boxSizing: 'border-box' }} />}
                  </FieldRow>
                  <Divider />
                  <FieldRow label={tr('Location')}>
                    {id => (
                      <>
                        <div style={{ display: 'flex', gap: '8px' }}>
                          <SmoothInput
                            id={id}
                            value={locationQuery}
                            onChange={e => { setLocationQuery(e.target.value); setLocationSaved(false); }}
                            onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); saveLocation(); } }}
                            placeholder={tr('Town or postcode…')}
                            className="field"
                            wrapperStyle={{ flex: 1 }}
                          />
                          <button type="button" onClick={saveLocation} disabled={savingLocation || locationSaved} className="ghost-btn"
                            style={{ fontSize: 'var(--text-sm)', whiteSpace: 'nowrap', color: locationSaved ? 'var(--green-deep)' : undefined, borderColor: locationSaved ? 'var(--green-deep)' : undefined }}>
                            {savingLocation ? tr('Saving…') : locationSaved ? tr('Saved ✓') : tr('Save')}
                          </button>
                        </div>
                        {locationMsg && (
                          <p role="alert" style={{ fontSize: '13px', color: 'var(--red-mild)', margin: '8px 0 0' }}>
                            {locationMsg}
                          </p>
                        )}
                        <TownSwitch hidden={Boolean(profileData?.townHidden)}
                          onSaved={townHidden => setProfileData(p => ({ ...p, townHidden }))} />
                      </>
                    )}
                  </FieldRow>

                  {msg && (
                    <p role="alert" style={{ fontSize: 'var(--text-sm)', color: msg === tr('Profile saved.') ? 'var(--blue-deep)' : 'var(--red-error)', fontWeight: 500, marginTop: '8px' }}>
                      {msg}
                    </p>
                  )}

                  <div className="pe-savebar" style={{
                    position: 'sticky', bottom: 0, zIndex: 1,
                    marginTop: '20px',
                    padding: '12px 0 16px',
                    background: 'var(--canvas)',
                    borderTop: '1px solid var(--hairline)',
                  }}>
                  <button
                    type="submit"
                    disabled={saving}
                    style={{
                      width: '100%',
                      background: 'var(--action-fill)',
                      color: 'var(--action-ink)',
                      border: 'none',
                      borderRadius: '9999px',
                      padding: '14px 0',
                      fontSize: '16px',
                      fontWeight: 600,
                      fontFamily: 'inherit',
                      cursor: 'pointer',
                    }}
                  >
                    {saving ? tr('Saving…') : tr('Save Profile')}
                  </button>
                  </div>
                </form>
              </div>
            </BlurFade>
          </div>

          {/* RIGHT: Reviews + Verification + Account */}
          <div style={{ display: 'flex', flexDirection: 'column', gap: '20px' }}>

            {/* Verification card */}
            <BlurFade delay={4}>
              <div className="pe-card" style={card}>
                {sectionHeader(tr('Verification'))}

                {/* Phone */}
                <div style={{ border: '1.5px solid var(--border)', borderRadius: '14px', padding: '18px', marginBottom: '12px', display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  <div style={{ display: 'flex', flexWrap: 'wrap', gap: '4px 12px', alignItems: 'center', justifyContent: 'space-between' }}>
                    <div>
                      <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)' }}>{tr('Phone number')}</p>
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '2px 0 0' }}>{profileData?.phone || tr('No number on file')}</p>
                    </div>
                    {profileData?.phoneVerified
                      ? verBadge(true)
                      : <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', fontWeight: 600, whiteSpace: 'nowrap' }}>{tr('Not verified')}</span>
                    }
                  </div>

                  {!editingPhone ? (
                    <button onClick={() => { setEditingPhone(true); setPhoneMsg(''); setNewPhone(profileData?.phone || ''); }}
                      className="ghost-btn" style={{ alignSelf: 'flex-start', fontSize: 'var(--text-xs)', padding: '5px 14px' }}>
                      {tr('Change number')}
                    </button>
                  ) : (
                    <div style={{ display: 'flex', gap: '8px', flexWrap: 'wrap' }}>
                      <SmoothInput value={newPhone} onChange={e => { setNewPhone(e.target.value); setPhoneMsg(''); }} type="tel" autoComplete="tel"
                        aria-label={tr('Phone number')} aria-invalid={!!phoneMsg} aria-describedby={phoneMsg ? 'profile-phone-error' : undefined}
                        placeholder="+1 416 555 0123" className="field" wrapperStyle={{ flex: '1 1 160px', width: 'auto' }} />
                      <button onClick={savePhone} disabled={savingPhone} className="primary-btn" style={{ fontSize: 'var(--text-sm)' }}>{savingPhone ? tr('Saving…') : tr('Save')}</button>
                      <button onClick={() => setEditingPhone(false)} className="ghost-btn" style={{ fontSize: 'var(--text-sm)' }}>{tr('Cancel')}</button>
                      {phoneMsg && <p id="profile-phone-error" role="alert" style={{ flexBasis: '100%', fontSize: 'var(--text-sm)', color: 'var(--red-error)', margin: 0 }}>{phoneMsg}</p>}
                    </div>
                  )}

                </div>

                {/* ID */}
                <div style={{ border: '1.5px solid var(--border)', borderRadius: '14px', padding: '18px', display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  <div style={{ display: 'flex', flexWrap: 'wrap', gap: '4px 12px', alignItems: 'center', justifyContent: 'space-between' }}>
                    <div>
                      <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)' }}>{tr('ID document')}</p>
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '2px 0 0' }}>{tr("Driver's licence or passport")}</p>
                    </div>
                    {profileData?.verificationStatus === 'VERIFIED'
                      ? verBadge(true)
                      : profileData?.verificationStatus === 'PENDING'
                      ? <span style={{ fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', fontWeight: 600, whiteSpace: 'nowrap' }}>{tr('Under review')}</span>
                      : <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', fontWeight: 600, whiteSpace: 'nowrap' }}>{idRejected ? tr('Not accepted') : tr('Not submitted')}</span>
                    }
                  </div>
                  {idRejected && (
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0, lineHeight: 1.5 }}>
                      {tr('We could not confirm your last document. Please upload a clear photo of the whole ID.')}
                    </p>
                  )}
                  {(idRejected || profileData?.verificationStatus === 'NONE' || !profileData?.verificationStatus) && (
                    <div style={{ display: 'flex', gap: '8px', alignItems: 'center', flexWrap: 'wrap' }}>
                      <input type="file" accept="image/*,.pdf" aria-label={tr('ID document')} onChange={handleIdSelect}
                        style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', flex: 1, minWidth: 0 }} />
                      {idFile && (
                        <button onClick={uploadId} disabled={uploadingId} className="primary-btn" style={{ fontSize: 'var(--text-sm)' }}>
                          {uploadingId ? tr('Uploading…') : tr('Upload')}
                        </button>
                      )}
                    </div>
                  )}
                  {idMsg && <p role="status" style={{ fontSize: 'var(--text-sm)', color: idMsg === tr('ID uploaded. Verification pending review.') ? 'var(--blue-deep)' : MUTED, fontWeight: 500 }}>{idMsg}</p>}
                </div>
              </div>
            </BlurFade>

            {/* Emergency Contacts — elders only. Managed inline, right inside Profile. */}
            {isElder && (
              <BlurFade delay={4}>
                <div className="pe-card" style={card}>
                  <h2 style={{ fontSize: 'var(--text-lg)', margin: '0 0 6px' }}>
                    {tr('Emergency Contacts')}
                    {emLoadState === 'ready' && (
                      <span style={{ fontSize: '16px', color: 'var(--ink-4)', marginLeft: '8px' }}>
                        ({emContacts.length}/3)
                      </span>
                    )}
                  </h2>
                  <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', marginBottom: '16px', lineHeight: 1.5 }}>
                    {tr("People we'll alert if you don't check in for several days, or when you press SOS.")}
                  </p>

                  {emLoadState === 'loading' ? (
                    <p style={{ color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>
                  ) : emLoadState === 'failed' ? (
                    <LoadFailed onRetry={loadEmContacts} style={{ border: 'none', padding: 0, margin: 0 }} />
                  ) : emContacts.length === 0 ? (
                    <div className="empty" style={{ border: '1.5px solid var(--border)', borderRadius: '14px', padding: '20px', textAlign: 'center' }}>
                      <p style={{ fontSize: 'var(--text-sm)', color: MUTED, margin: 0 }}>
                        {tr('No emergency contacts yet. Add up to 3 people who care about you.')}
                      </p>
                    </div>
                  ) : (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
                      {emContacts.map(c => (
                        <div key={c.id} style={{ display: 'flex', alignItems: 'center', gap: '12px', border: '1px solid var(--border)', borderRadius: '12px', padding: '12px 14px' }}>
                          <div style={{ flex: 1, minWidth: 0 }}>
                            <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', margin: 0 }}>{c.name}</p>
                            <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '1px 0 0' }}>
                              {c.relationship ? `${c.relationship} · ` : ''}{c.phone}
                            </p>
                            {c.needsCountryCode && (
                              <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink)', margin: '2px 0 0' }}>
                                {tr("Texts may not reach this number. Remove it, then add it again with its country code.")}
                              </p>
                            )}
                          </div>
                          <button type="button" onClick={() => setEmPendingRemove(c)} className="danger-text" style={{
                            flexShrink: 0, background: 'transparent',
                            border: '1.5px solid var(--border)', borderRadius: '9999px',
                            padding: '6px 14px', fontSize: 'var(--text-sm)', fontWeight: 600,
                            minHeight: '44px',
                            fontFamily: 'inherit', cursor: 'pointer',
                          }}>
                            <Spoken words={`${tr('Remove')}, ${c.name}`}>
                              {tr('Remove')}
                            </Spoken>
                          </button>
                        </div>
                      ))}
                    </div>
                  )}

                  {emMsg && (
                    <p role="alert" className={emMsg === tr('Contact added.') ? undefined : 'danger-text'} style={{ fontSize: 'var(--text-sm)', fontWeight: 500, marginTop: '12px', color: emMsg === tr('Contact added.') ? 'var(--blue-deep)' : undefined }}>
                      {emMsg}
                    </p>
                  )}

                  {/* Add form — appears inline, no page change */}
                  {emLoadState === 'ready' && emContacts.length < 3 && (
                    emShowAdd ? (
                      <form onSubmit={addEmContact} style={{ display: 'flex', flexDirection: 'column', gap: '12px', marginTop: '16px', borderTop: '1px solid var(--hairline)', paddingTop: '16px' }}>
                        <div className="two-col-grid" style={{ gap: '12px' }}>
                          <div>
                            <label htmlFor="profile-ec-name" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('Name')}</label>
                            <SmoothInput id="profile-ec-name" {...emF('name')} className="field" placeholder={tr('Contact name')} required />
                          </div>
                          <div>
                            <label htmlFor="profile-ec-phone" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('Phone')}</label>
                            <SmoothInput id="profile-ec-phone" type="tel" {...emF('phone')} className="field" placeholder="+1 555 000 0000" required />
                          </div>
                        </div>
                        <div className="two-col-grid" style={{ gap: '12px' }}>
                          <div>
                            <label htmlFor="profile-ec-relationship" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('Relationship')}</label>
                            <SmoothInput id="profile-ec-relationship" {...emF('relationship')} className="field" placeholder={tr('Daughter, Doctor…')} />
                          </div>
                          <div>
                            <label htmlFor="profile-ec-inactivity-days" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('Alert after (days)')}</label>
                            <SmoothInput id="profile-ec-inactivity-days" {...emF('inactivityDays')} type="number" min={1} max={30} className="field" />
                          </div>
                        </div>
                        <div style={{ display: 'flex', gap: '10px' }}>
                          <button type="submit" disabled={emAdding} className="btn-confirm" style={{ flex: 1, fontSize: 'var(--text-sm)' }}>
                            {emAdding ? tr('Adding…') : tr('Add Contact')}
                          </button>
                          <button type="button" onClick={() => { setEmShowAdd(false); setEmMsg(''); }} className="ghost-btn" style={{ flex: 1, fontSize: 'var(--text-sm)' }}>
                            {tr('Cancel')}
                          </button>
                        </div>
                      </form>
                    ) : (
                      <button type="button" onClick={() => { setEmShowAdd(true); setEmMsg(''); }} className="ghost-btn"
                        style={{ width: '100%', marginTop: '16px', fontSize: 'var(--text-sm)', minHeight: '44px' }}>
                        {tr('Add contact')}
                      </button>
                    )
                  )}
                </div>
              </BlurFade>
            )}

            {/* My Family — link card next to Emergency Contacts (kept separate). */}
            {isElder && (
              <BlurFade delay={4}>
                <div className="pe-card" style={card}>
                  <h2 style={{ fontSize: 'var(--text-lg)', margin: '0 0 6px' }}>{tr('My Family')}</h2>
                  <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', marginBottom: '16px', lineHeight: 1.5 }}>
                    {tr("Link your family so they can see you're safe. They only see the friendships you choose to share, and you can remove anyone at any time.")}
                  </p>
                  <button
                    type="button"
                    onClick={() => askBeforeLeaving(() => navigate('/family'))}
                    className="ghost-btn"
                    style={{ width: '100%', fontSize: 'var(--text-sm)', minHeight: '44px' }}
                  >
                    {tr('Manage My Family')}
                  </button>
                </div>
              </BlurFade>
            )}

            {/* Reviews received */}
            <BlurFade delay={4}>
              <div className="pe-card" style={card}>
                <h2 style={{ fontSize: 'var(--text-lg)', margin: '0 0 16px' }}>
                  {tr('Reviews Received')}{' '}{reviews.length > 0 && (
                    <span style={{ fontSize: '16px', color: 'var(--ink-4)' }}>({reviews.length})</span>
                  )}
                </h2>
                {reviewsFailed && <LoadFailed onRetry={loadReviews} />}
                {!reviewsFailed && reviews.length === 0 && (
                  <div className="empty" style={{ textAlign: 'center', padding: '24px 0' }}>
                    <div style={{ width: '48px', height: '48px', borderRadius: '14px', background: 'var(--surface)', border: '1px solid var(--blue-soft)', margin: '0 auto 12px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                      <StarIcon size={20} color={STAR_GOLD} strokeWidth={2} fill={STAR_GOLD} />
                    </div>
                    <p style={{ fontSize: 'var(--text-sm)', color: MUTED }}>{tr('No reviews yet. Complete a service to receive your first review.')}</p>
                  </div>
                )}
                <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  {reviews.map(r => (
                    <div key={r.id} style={{ border: '1px solid var(--border)', borderRadius: '14px', padding: '16px', display: 'flex', flexDirection: 'column', gap: '8px' }}>
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '10px' }}>
                        <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', minWidth: 0, overflowWrap: 'anywhere' }}>
                          <PersonLink userId={r.reviewerName && r.reviewerId}>{r.reviewerName}</PersonLink>
                          {/* Written by a family member for them. Safety reports stay
                              anonymous — the server sends no name for those, so there
                              is simply nothing here to show. */}
                          {r.actedByName && (
                            <span style={{ fontWeight: 600, color: 'var(--gold-deep)' }}>{' '}{tr('· written by {actedByName}', { actedByName: r.actedByName })}</span>
                          )}
                        </p>
                        <Stars rating={r.rating} />
                      </div>
                      {r.tags?.length > 0 && (
                        <div style={{ display: 'flex', flexWrap: 'wrap', gap: '4px' }}>
                          {r.tags.map(t => (
                            <span key={t} style={{ fontSize: 'var(--text-xs)', fontWeight: 600, background: 'var(--surface-2)', color: 'var(--ink-slate)', padding: '4px 11px', borderRadius: '9999px' }}>{tr(t)}</span>
                          ))}
                        </div>
                      )}
                      {r.comment && <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', lineHeight: 1.6 }}>{r.comment}</p>}
                      <p style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-4)' }}>{parseServerDate(r.createdAt)?.toLocaleDateString(dateLocale())}</p>
                    </div>
                  ))}
                </div>
              </div>
            </BlurFade>

            {/* Account */}
            <BlurFade delay={5}>
              <div className="pe-card" style={{
                background: 'var(--canvas)',
                borderRadius: '18px',
                padding: '20px 24px',
                border: `1px solid ${BORDER}`,
              }}>
                <h2 style={{ fontSize: 'var(--text-lg)', margin: '0 0 14px' }}>
                  {tr('Account')}
                </h2>

                {/* Username */}
                {profileData?.username && (
                  <div style={{ marginBottom: '10px', padding: '10px 14px', background: 'var(--surface)', borderRadius: '10px' }}>
                    <p style={{ fontSize: '13px', fontWeight: 600, color: MUTED, margin: '0 0 2px' }}>{tr('Username')}</p>
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink)', margin: 0 }}>@{profileData.username}</p>
                  </div>
                )}

                {/* Linked Google account */}
                {profileData?.authProvider === 'GOOGLE' && profileData?.email && (
                  <div style={{ marginBottom: '10px', padding: '10px 14px', background: 'var(--info-wash)', border: '1px solid var(--info-line)', borderRadius: '10px', display: 'flex', alignItems: 'center', gap: '8px' }}>
                    <svg width="16" height="16" viewBox="0 0 24 24" fill="none">
                      <path d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z" fill="#4285F4"/>
                      <path d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z" fill="#34A853"/>
                      <path d="M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.07H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.93l3.66-2.84z" fill="#FBBC05"/>
                      <path d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.84c.87-2.6 3.3-4.53 6.16-4.53z" fill="#EA4335"/>
                    </svg>
                    <div>
                      <p style={{ fontSize: '13px', fontWeight: 600, color: 'var(--blue-deep)', margin: '0 0 1px' }}>{tr('Linked Google account')}</p>
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink)', margin: 0 }}>{profileData.email}</p>
                    </div>
                  </div>
                )}

                {/* Change Password when a password exists; Set a Password for
                    Google-only accounts so they can also sign in with a password */}
                {profileData && profileData.hasPassword !== undefined && (
                  <button
                    type="button"
                    onClick={() => askBeforeLeaving(() => navigate('/profile/change-password'))}
                    className="ghost-btn"
                    style={{ width: '100%', fontSize: 'var(--text-sm)', minHeight: '44px', marginBottom: '10px' }}
                  >
                    {profileData.hasPassword ? tr('Change Password') : tr('Set a Password')}
                  </button>
                )}
                <AccountData />
              </div>
            </BlurFade>

          </div>
        </div>
      </div>

      <LeaveDialog isWriting={hasSomethingUnsaved} />

      <ConfirmDialog
        open={!!emPendingRemove}
        danger
        title={emPendingRemove?.name ? tr('Remove {name}?', { name: emPendingRemove.name }) : tr('Remove this contact?')}
        message={tr('They will no longer be alerted if you trigger an SOS or go inactive. You can add them again later.')}
        confirmLabel={tr('Remove Contact')}
        cancelLabel={tr('Keep')}
        loading={emRemoving}
        onConfirm={() => emPendingRemove && removeEmContact(emPendingRemove.id)}
        onCancel={() => setEmPendingRemove(null)}
      />
    </div>
  );
}
