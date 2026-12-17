import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { translate, type Lang, type MessageKey } from './i18n';

type Theme = 'light' | 'dark';

interface Preferences {
  theme: Theme;
  lang: Lang;
  toggleTheme: () => void;
  toggleLang: () => void;
  t: (key: MessageKey) => string;
}

const PreferencesContext = createContext<Preferences | null>(null);

function read(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function write(key: string, value: string) {
  try {
    localStorage.setItem(key, value);
  } catch {
    // storage unavailable: preference lasts for this page only
  }
}

function initialTheme(): Theme {
  const stored = read('smartHiring.theme');
  if (stored === 'light' || stored === 'dark') return stored;
  return typeof window !== 'undefined' && window.matchMedia?.('(prefers-color-scheme: dark)').matches
    ? 'dark'
    : 'light';
}

export function PreferencesProvider({ children }: { children: ReactNode }) {
  const [theme, setTheme] = useState<Theme>(initialTheme);
  const [lang, setLang] = useState<Lang>(() => (read('smartHiring.lang') === 'ar' ? 'ar' : 'en'));

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    write('smartHiring.theme', theme);
  }, [theme]);

  useEffect(() => {
    document.documentElement.lang = lang;
    document.documentElement.dir = lang === 'ar' ? 'rtl' : 'ltr';
    write('smartHiring.lang', lang);
  }, [lang]);

  const toggleTheme = useCallback(() => setTheme((v) => (v === 'dark' ? 'light' : 'dark')), []);
  const toggleLang = useCallback(() => setLang((v) => (v === 'ar' ? 'en' : 'ar')), []);
  const value = useMemo(
    () => ({ theme, lang, toggleTheme, toggleLang, t: (key: MessageKey) => translate(lang, key) }),
    [theme, lang, toggleTheme, toggleLang]
  );
  return <PreferencesContext.Provider value={value}>{children}</PreferencesContext.Provider>;
}

const fallback: Preferences = {
  theme: 'light',
  lang: 'en',
  toggleTheme: () => undefined,
  toggleLang: () => undefined,
  t: (key) => translate('en', key),
};

export function usePreferences(): Preferences {
  return useContext(PreferencesContext) ?? fallback;
}
