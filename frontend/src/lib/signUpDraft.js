let draft = null;

/** Keep the sign-up fields in memory while the language changes. Never the password. */
export function keepSignUpDraft({ username, email, role, agreed }) {
  draft = { username, email, role, agreed };
}

export const signUpDraft = () => draft;

export function clearSignUpDraft() {
  draft = null;
}
