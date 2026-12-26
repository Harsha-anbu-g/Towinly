# Design

Visual system for Towinly ("editorial tech journal on warm paper"). User-approved 2026-07-05.

**Every value lives in `frontend/src/index.css`.** This file says what each token is for and why; look the value up there. CI rejects raw hex colours in JSX (`npm run check:tokens`).

## Theme

Light, warm, editorial. Warm parchment canvas with white cards; elevation via hairline borders and surface contrast — **no drop shadows** on cards. A whisper of sky in page-level gradients. Never dark canvas **by default**.

**Night mode (added 2026-07-05, user-requested):** an opt-in dark theme behind the NavBar
account-menu / drawer toggle ("Night mode"), persisted in `localStorage("towinly-theme")`,
applied as `[data-theme="dark"]` on `<html>` (pre-paint script in `frontend/index.html`,
owned by `src/context/ThemeContext.jsx` after mount). Light stays the only default; the OS
preference is never followed (elder predictability). The night palette is the same warm
cast — charcoal page and cards (cards stay *lighter* than the page:
elevation grammar preserved), warm hairlines, ink ramp inverted at ≥4.5:1. Brand hues are
untouched; text-role hues (deep blue, trust and achieved green, semantic reds) lighten
only as far as contrast on dark requires, inside the same families. Full spec:
`docs/superpowers/specs/2026-07-05-night-mode-design.md`; tokens: the `[data-theme="dark"]`
block in `frontend/src/index.css`.

## Color

A colour value changes only when Harsha asks for that change. Sky-blue is reserved for actions.

| Token | Role |
|---|---|
| `--blue` | Primary actions, links, focus, active trail |
| `--blue-deep` / `--blue-teal` | Action text on light, wordmark |
| `--blue-tint` / `--blue-wash` | Info fills, trust-chip fills |
| `--blue-soft` | Borders on sky-tinted surfaces |
| `--leaf` | Success text and accents |
| `--trust-gold` | The word "trust", trust badges, trust icons. Tortoise green since 2026-11-15 (owner pick to match the app); the token keeps its old name |
| `--green-deep` | Achieved/trusted badge |
| `--canvas` | Cards |
| `--surface` | Page canvas (warm parchment, chosen on 2026-07-05 after a live comparison, over Impeccable's near-neutral) |
| `--surface-2` / `--surface-pearl` | Secondary fills |
| `--border` / `--border-soft` | Hairlines (the elevation system) |
| `--ink` / `--ink-2` / `--ink-slate` | Text ramp |
| `--red` | Count badges and the SOS button on the Emergency Contacts page |
| `--red-deep` | SOS in the top bar, outline and text with no fill (Harsha, 2026-12-22) |
| `--red-error` | Errors |

Reds are semantic only, never decoration; night mode lightens them.

Decorative blue is banned: card titles, labels, eyebrows are ink/slate. Blue = "you can act here."

## Typography

- **Display (`--font-display`):** Newsreader (Google Fonts, loaded in `frontend/index.html`), **weight 400 only**, tracking −0.02em. All h1/h2 + the tagline. Never bold; emphasis via size or italic (e.g. the italic "two" in the tagline).
- **Body (`--font-body`):** SF Pro Text stack. `--text-base` for body; 1.47–1.6 line-height; max measure ~65ch.
- **UI sans (`--font-sans`):** SF Pro Display stack — wordmark, chips, tabular numerals (counters).
- Scale: `--text-xs` to `--text-3xl`. `--text-sm` is the floor for reading text; `--text-xs` is for badges and fine print only.
- Landing sections: one size for every heading and one for all other text (Harsha, 2026-12-20): `HEADING` and `TEXT` in `frontend/src/data/landingContent.jsx`. The hero headline shrinks to stay on one line, and stacks when that would make it too small (2026-12-25).

## Components

- **Cards:** white, `1px solid var(--border)`, the `.card` class. No shadow; hover = warm hairline tint + whisper (`.lift`).
- **Buttons:** one **filled** sky-blue pill primary per screen (44px min height); secondary = outlined hairline pill; tertiary = text button. Never outlined-primary (elder affordance).
- **Inputs:** full visible box on `--surface` fill, `--border` hairline, `--radius-md`, calm sky focus glow. Never borderless/bottom-border-only.
- **Trust artifacts:** "+N" and "trust" words in the trust green. Landing page ladder: sky-wash chips with `--blue-soft` hairline, one icon per step, and the turtle mark on the goal step. Signed-in ladder: a green bar with the tortoise riding on it. The trust icon is `TrustShell` (main) or `TrustHexagon`, never a shield (Harsha, 2026-12-22).
- **Landing sections:** one ordinary scrolling page with everything on one centre line. On laptops each section fills one screen under the top bar; a hairline sets the sections apart (2026-12-25). The journey line with the tortoise runs down the right edge on screens wider than 740px.

## Layout

- 8px spacing scale (`--space-1..16`); `--space-16` between sections ("one idea per screen").
- Inside pages: widths, columns and list layout are set in `frontend/src/index.css` (`--page`, `--gutter`, `.rows`), and a new page uses `<main className="page">` with `.page-title`, `.page-lead` and `.page-back`, never its own width or side padding. On laptops the menu is `components/SideMenu.jsx`, flush with the left edge (Harsha, 2026-12-25); avoid rows that stretch too long and large empty areas; one wide card per row was tried and rejected (Harsha, 2026-12-25). Leave space between list items (2026-12-25). Text lines stay within about 75 characters, left-aligned. The small email and password pages use `NoteCard`. The landing page is wider, and its two text sizes grow with the window. Admin keeps its own width.
- Responsive: stacked below 640/900px breakpoints; wide content scrolls in its own container.
- New code uses the tokens in `frontend/src/index.css`, not raw values: the radius, spacing and type scales as well as the colours.
- Ready classes: `.btn-primary`, `.ghost-btn`, `.btn-text`, `.card`, `.field`, `.pill`.
- Tap targets are at least 44px.
- Keyboard focus shows a 2px `--blue` outline; never remove it without a visible alternative. Every meaningful image carries `alt` text.

## Motion

Emil Kowalski rules (see `.claude/skills/review-animations`): UI motion <300ms, ease-out/custom curves only (no ease-in, no bounce), `transform`/`opacity` only, interruptible, frequency-appropriate, asymmetric enter/exit, `prefers-reduced-motion` honored (near-zero duration, content never hidden). Entrance reveals use the `.bf` blur-fade with stagger. The logo drawing itself runs longer: the trust shell in the landing headline plays once and at the speed of the logo intro (Harsha, 2026-12-22).
