import { useId, useLayoutEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Users, UserPlus, FileText, Newspaper, CalendarHeart, ChevronDown, Ellipsis, HelpCircle, Gamepad2, Siren, Plus, HeartHandshake, ScrollText, Pencil } from 'lucide-react';
import { tr } from '../i18n';

const homeSections = (role) => {
  if (role === 'FAMILY') return [['parents', tr('My Parents'), Users], ['add', tr('Add Parent'), UserPlus], ['news', tr('News'), Newspaper]];
  if (role === 'HELPER') return [['connections', tr('My Elders'), Users], ['browse', tr('Offer Help'), FileText], ['requests', tr('Add Friends'), UserPlus]];
  return [['connections', tr('My Helpers'), Users], ['needs', tr('Posted Help'), FileText], ['friends', tr('Add Friends'), UserPlus]];
};

const isOpenPage = (pathname, to) => pathname === to || pathname.startsWith(to + '/');

function SideLink({ to, label, icon: Icon, pathname, under = to }) {
  const active = isOpenPage(pathname, under);
  return (
    <Link to={to} className="side-link" aria-current={active ? 'page' : undefined}>
      <Icon size={20} strokeWidth={2} aria-hidden="true" />{label}
    </Link>
  );
}

function SideGroup({ label, icon: Icon, links, pathname }) {
  const listId = useId();
  const [open, setOpen] = useState(() => links.some(([to]) => isOpenPage(pathname, to)));
  if (links.length === 0) return null;
  const rows = links.map(([to, name, icon]) => <SideLink key={to} to={to} label={name} icon={icon} pathname={pathname} />);
  if (links.length === 1) return rows;
  return (
    <>
      <button type="button" className="side-link" aria-expanded={open} aria-controls={listId} onClick={() => setOpen(o => !o)}>
        <Icon size={20} strokeWidth={2} aria-hidden="true" />{label}
        <ChevronDown className="side-arrow" size={20} strokeWidth={2} aria-hidden="true" />
      </button>
      <div id={listId} className="side-group" hidden={!open}>{rows}</div>
    </>
  );
}

export default function SideMenu({ tabs, role, isElder, showFamilyHome, pathname }) {
  useLayoutEffect(() => {
    const root = document.documentElement;
    root.setAttribute('data-side', '');
    return () => root.removeAttribute('data-side');
  }, []);

  const row = { pathname };
  return (
    <div className="side">
      <nav className="side-in" aria-label={tr('Menu')}>
        {tabs || (
          <>
            {homeSections(role).map(([id, label, icon]) => (
              <SideLink key={id} {...row} to={`/dashboard?tab=${id}`} label={label} icon={icon}
                under={id === 'parents' ? '/family-home' : undefined} />
            ))}
            {isElder && (
              <Link to="/dashboard?tab=post" className="btn-ghost dash-ask">
                <Plus size={18} strokeWidth={2.2} aria-hidden="true" />{tr('Ask Help')}
              </Link>
            )}
          </>
        )}
        <div className="side-line" />
        <SideGroup key={`family-${pathname}`} {...row} label={tr('Family')} icon={HeartHandshake} links={[
          isElder && ['/family', tr('My Family'), Users],
          isElder && ['/what-i-pass-on', tr('My boxes'), ScrollText],
          showFamilyHome && ['/family-home', tr('Family Home'), HeartHandshake],
          ['/reunion', tr('Reunion'), CalendarHeart],
        ].filter(Boolean)} />
        <SideGroup key={`more-${pathname}`} {...row} label={tr('More')} icon={Ellipsis} links={[
          ['/game', tr('Peekaboo'), Gamepad2],
          ['/how-it-works', tr('Guide'), HelpCircle],
          ['/feedback', tr('Give feedback'), Pencil],
          isElder && ['/emergency-contacts', tr('Emergency Contacts'), Siren],
        ].filter(Boolean)} />
      </nav>
    </div>
  );
}
