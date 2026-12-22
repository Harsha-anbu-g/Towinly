export default function TrustHexagon({ size = 24, strokeWidth = 2, color = 'currentColor', ...rest }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke={color}
      strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" {...rest}>
      <path d="M3 12 L7.5 4.2 H16.5 L21 12 L16.5 19.8 H7.5 Z" />
    </svg>
  );
}
