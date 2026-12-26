import { tr } from '../i18n';

const FRONT_TITLE = 'Towinly: Connecting Generations';

const TITLES = [
  ['/register', () => tr('Create account')],
  ['/login', () => tr('Log in')],
  ['/feedback', () => tr('Give feedback')],
  ['/how-it-works', () => tr('How it works')],
  ['/dashboard', () => tr('Home')],
  ['/profile/change-password', () => tr('Change Password')],
  ['/profile', () => tr('Profile')],
  ['/emergency-contacts', () => tr('Emergency Contacts')],
  ['/family-home', () => tr('Family Home')],
  ['/family', () => tr('My Family')],
  ['/what-i-pass-on', () => tr('My boxes')],
  ['/messages', () => tr('Messages')],
  ['/streaks', () => tr('Daily check-in')],
  ['/game', () => tr('Peekaboo')],
  ['/trust', () => tr('Trust Score')],
  ['/reunion', () => tr('Reunion')],
  ['/privacy', () => tr('Privacy Policy')],
  ['/terms', () => tr('Terms of Service')],
  ['/check-email', () => tr('Confirm your email')],
  ['/forgot-password', () => tr('Reset your password')],
  ['/reset-password', () => tr('Choose a new password')],
];

/** The words for the browser tab on this address, in the reader's language. */
export function pageTitle(pathname) {
  const found = TITLES.find(([start]) => pathname === start || pathname.startsWith(`${start}/`));
  return found ? [found[1](), 'Towinly'].join(' · ') : FRONT_TITLE;
}
