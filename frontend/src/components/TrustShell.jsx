import { CELLS, DRAW } from './tortoiseMarkPaths';

const VIEWBOX = '285 395 680 680';
const UNITS_PER_STROKE = 680 / 24;
const SHELL = DRAW.find(([id]) => id === 'shell').at(-1);
const LINES = CELLS.map((cell) => cell.at(-1));

export default function TrustShell({ size = 24, strokeWidth = 2, color = 'currentColor', ...rest }) {
  const outline = strokeWidth * UNITS_PER_STROKE;
  return (
    <svg width={size} height={size} viewBox={VIEWBOX} fill="none" stroke={color}
      strokeLinecap="round" strokeLinejoin="round" {...rest}>
      <path d={SHELL} strokeWidth={outline} strokeLinejoin="miter" strokeMiterlimit={4} />
      {LINES.map((d) => (
        <path key={d.slice(0, 24)} d={d} strokeWidth={outline * 0.75} />
      ))}
    </svg>
  );
}
