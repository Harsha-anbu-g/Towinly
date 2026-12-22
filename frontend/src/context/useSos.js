import { createContext, useContext } from 'react';

export const SosContext = createContext(null);

export function useSos() {
  const sos = useContext(SosContext);
  if (!sos) throw new Error('useSos needs SosProvider above it');
  return sos;
}
