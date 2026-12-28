import { Link } from 'react-router-dom';

export default function PersonLink({ userId, photo = false, style, children }) {
  if (!userId) return children;
  return (
    <Link
      to={`/user/${userId}`}
      className={photo ? 'person-link person-photo' : 'person-link'}
      aria-hidden={photo || undefined}
      tabIndex={photo ? -1 : undefined}
      style={style}
    >
      {children}
    </Link>
  );
}
