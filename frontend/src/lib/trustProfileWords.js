import { tr } from '../i18n';

const WORDS = {
  'About you': () => tr('About you'),
  'Introduce yourself': () => tr('Introduce yourself'),
  'Share more about you': () => tr('Share more about you'),
  'Verify yourself': () => tr('Verify yourself'),
  'Profile photo': () => tr('Profile photo'),
  'Short bio': () => tr('Short bio'),
  'Date of birth': () => tr('Date of birth'),
  Occupation: () => tr('Occupation'),
  'Your interests': () => tr('Your interests'),
  'Your hobbies': () => tr('Your hobbies'),
  'Social link': () => tr('Social link'),
  'Phone verified': () => tr('Phone verified'),
  'ID verified': () => tr('ID verified'),
  'Verify your phone number in Profile.': () => tr('Verify your phone number in Profile.'),
  'Upload a government ID in Profile → Verification.': () => tr('Upload a government ID in Profile → Verification.'),
  'Add a clear photo of yourself.': () => tr('Add a clear photo of yourself.'),
  'Write a few lines about yourself.': () => tr('Write a few lines about yourself.'),
  'Add your date of birth.': () => tr('Add your date of birth.'),
  'Add what you do — it helps others feel comfortable.': () => tr('Add what you do. It helps others feel comfortable.'),
  'Add at least one. Shared interests start friendships.': () => tr('Add at least one. Shared interests start friendships.'),
  'Link your Facebook or Instagram.': () => tr('Link your Facebook or Instagram.'),
};

/** The server writes the trust checklist in English; this gives it in the reader's language. */
export const profileWords = (text) => WORDS[text]?.() ?? text;
