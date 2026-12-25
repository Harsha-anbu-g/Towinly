import { readdirSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, test } from 'vitest'

const RULES = [
  {
    rule: 'trust is never shown with a shield',
    broken: /(?<!Confirm|['"`])Shield|['"`/]shield|shield[\w-]*\.(?:png|svg|webp|jpe?g)/g,
    allowed: { 'pages/Admin.jsx': 3 },
    catches: ['<ShieldCheck size={20} />', "import { Shield } from 'lucide-react'", '<FaShieldAlt />', '<img src="/shield-check.png" />', '<img src="/trust-shield.png" />'],
    passes: ['<TrustShell size={20} />', "tr('Shield your PIN')"],
  },
  {
    rule: 'surfaces are set apart by hairline borders, never drop shadows',
    broken: /box-?shadow['"]?\s*[:=](?:(?!,\s*['"]?\w+['"]?\s*:)[^;}])*?(?:(?<!inset |\d(?:px|r?em)? )(?<![\d.-])-?[\d.]+(?:px|r?em)? +(?:0 +)?-?(?=[\d.]*[1-9])[\d.]+(?:px|r?em)|var\(--shadow-)|(?<![\w-])(?:drop-)?shadow-(?:xs|sm|md|lg|xl|2xl)\b|className=(?:"[^"]*|\{(?:\$\{[^}]*\}|[^}])*)(?<![\w-])shadow(?:-\[|(?=[\s"'`]))|drop-shadow\(/gi,
    allowed: { 'components/NavBar.jsx': 2, 'index.css': 3 },
    catches: [
      "boxShadow: '0 8px 24px rgba(0,0,0,0.1)'",
      "boxShadow: open ? '0 2px 4px #000' : 'none'",
      "boxShadow: '0 0 0 1px #eee, 0 8px 24px #0002'",
      "boxShadow: 'inset 0 1px 0 #fff, 0 8px 24px #0002'",
      "boxShadow: '0 0 12px #0002'",
      "e.target.style.boxShadow = '0 2px 4px #000'",
      "boxShadow: 'var(--shadow-menu)'",
      '.card { box-shadow: 0 4px 16px rgba(0, 0, 0, 0.2); }',
      '<div className="card shadow-lg">',
      '<div className="card shadow">',
      '<div className={`card ${tone} shadow`}>',
      '<div className={`card shadow-[0_8px_24px_#0002]`}>',
      "boxShadow: '0 0.5rem 1rem #0003'",
      "filter: 'drop-shadow(0 2px 4px #000)'",
    ],
    passes: [
      "boxShadow: 'inset 0 1px 0 #fff'",
      "boxShadow: 'inset 0 -8px 12px #0001'",
      "boxShadow: 'inset -2px 0 8px #0001'",
      "boxShadow: focused ? '0 0 0 3px var(--ring)' : 'none'",
      "boxShadow: 'none', margin: '0 8px 24px'",
      "if (el.style.boxShadow === '') return;",
      'transition: border-color 0.15s, box-shadow 0.15s;',
      'box-shadow: 0 0 0 3px rgba(79, 163, 206, 0.22);',
    ],
  },
]

const SRC = path.resolve(import.meta.dirname, '..')
const sources = readdirSync(SRC, { recursive: true })
  .filter(file => /\.(jsx?|css)$/.test(file) && !/\.test\.jsx?$/.test(file) && !file.startsWith('test/'))
  .map(file => [file, readFileSync(path.join(SRC, file), 'utf8')])

const countIn = (code, broken) => (code.match(broken) ?? []).length

describe.each(RULES)('$rule', ({ broken, allowed, catches, passes }) => {
  test('holds in every page, component and style', () => {
    const found = sources.map(([file, code]) => [file, countIn(code, broken)]).filter(([, count]) => count > 0)
    expect(Object.fromEntries(found)).toEqual(allowed)
  })

  test.each(catches)('catches %s', code => expect(countIn(code, broken)).toBeGreaterThan(0))
  test.each(passes)('lets %s pass', code => expect(countIn(code, broken)).toBe(0))
})
