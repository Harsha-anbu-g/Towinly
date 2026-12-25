import { onDayInFull } from '../components/passOnLocks';
import { tr } from '../i18n';

const NEWLINE = '\r\n';

export const MY_DATA = {
  get fileName() { return tr('Towinly - my information.txt'); },

  get title() { return tr('Your Towinly information'); },

  get lead() {
    return tr(
      'This is everything Towinly holds about you on the day it was made. Keep it somewhere '
      + 'safe. Towinly does not keep a copy of this file for you.'
    );
  },

  get nothingHere() { return tr('Nothing here.'); },

  get noValue() { return tr('(nothing)'); },

  get sealedBoxNote() {
    return tr(
      'What is inside these is not in this file. Towinly locks your Sealed box with your '
      + 'password and cannot read it, so it cannot copy it out for you. To keep what is inside, '
      + 'open your Sealed box and save each thing yourself.'
    );
  },

  get saved() { return tr('Saved. Your copy of your information is in your downloads.'); },
  get failed() { return tr('We could not make your copy. Please try again.'); },
};

/**
 * Everything the server sent, as text the person can read.
 *
 * @param {object} body the /account/export response body
 * @param {{madeOn?: string}} [options] the day on the file, for a stable test
 * @returns {string}
 */
export function myDataAsText(body, { madeOn } = {}) {
  if (!body || typeof body !== 'object' || Object.keys(body).length === 0) {
    throw new Error('Nothing to copy: /account/export returned no data.');
  }

  const day = onDayInFull(madeOn || new Date().toISOString());
  const lines = [MY_DATA.title, tr('Made on {day}.', { day }), '', MY_DATA.lead];

  Object.entries(body).forEach(([key, value]) => {
    lines.push('', HEADINGS[key] || key);
    sectionLines(value).forEach((line) => lines.push(line));
    if (key === 'sealedBoxItems') lines.push(MY_DATA.sealedBoxNote);
  });

  lines.push('');
  return lines.join(NEWLINE);
}

/** Download everything the server sent as a text file on this computer. */
export function downloadMyData(body) {
  const url = URL.createObjectURL(new Blob([myDataAsText(body)], { type: 'text/plain;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = MY_DATA.fileName;
  link.click();
  URL.revokeObjectURL(url);
}

const HEADINGS = {
  get account() { return tr('Your account'); },
  get elderProfile() { return tr('Your profile'); },
  get helperProfile() { return tr('Your helper profile'); },
  get needsPosted() { return tr('The help you asked for'); },
  get reviewsGiven() { return tr('Reviews you wrote'); },
  get reviewsReceived() { return tr('Reviews people wrote about you'); },
  get emergencyContacts() { return tr('Your emergency contacts'); },
  get connections() { return tr('Your connections'); },
  get familyLinks() { return tr('Your family'); },
  get familyAlerts() { return tr('What your family was told'); },
  get delegatedPowers() { return tr('What your family can do for you'); },
  get powerRequests() { return tr('What your family asked to do'); },
  get passOnItems() { return tr('Your stories and letters'); },
  get sealedBoxItems() { return tr('What is in your Sealed box'); },
  get sealedBoxKeyholders() { return tr('Your Keyholders'); },
  get sealedBoxSettings() { return tr('Your Sealed box settings'); },
  get sealedBoxOpens() { return tr('Who opened your Sealed box'); },
};

function sectionLines(value) {
  if (Array.isArray(value)) {
    if (value.length === 0) return [MY_DATA.nothingHere];
    return value.flatMap(entryLines);
  }
  if (value && typeof value === 'object') return fieldLines(value, '- ', '  ');
  return [`- ${fieldValue(value)}`];
}

function entryLines(entry) {
  if (entry && typeof entry === 'object') return fieldLines(entry, '- ', '  ');
  return [`- ${fieldValue(entry)}`];
}

function fieldLines(object, firstPrefix, restPrefix) {
  return Object.entries(object).map(
    ([key, value], i) =>
      `${i === 0 ? firstPrefix : restPrefix}${fieldLabel(key)}: ${fieldValue(value)}`
  );
}

function fieldLabel(key) {
  const spaced = key.replace(/([a-z0-9])([A-Z])/g, '$1 $2').toLowerCase();
  return spaced.charAt(0).toUpperCase() + spaced.slice(1);
}

function fieldValue(value) {
  if (value === null || value === undefined || value === '') return MY_DATA.noValue;
  if (Array.isArray(value)) {
    return value.length === 0 ? MY_DATA.noValue : value.map(fieldValue).join(', ');
  }
  if (typeof value === 'object') return JSON.stringify(value);
  return String(value);
}
