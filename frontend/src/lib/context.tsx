import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { apiRequest, ensureCsrfCookie } from './api';
import type { Project, UserProfile } from '../types/api';

interface AppContextValue {
  user: UserProfile | null;
  authLoading: boolean;
  projects: Project[];
  activeProject: Project | null;
  setActiveProjectId: (id: string) => void;
  refreshProjects: () => Promise<Project[]>;
  refreshUser: () => Promise<UserProfile | null>;
  logout: () => Promise<void>;
  theme: 'dark' | 'light';
  toggleTheme: () => void;
}

const AppContext = createContext<AppContextValue | null>(null);

export function AppProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserProfile | null>(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [projects, setProjects] = useState<Project[]>([]);
  const [activeProjectId, setActiveProjectIdState] = useState<string | null>(() =>
    localStorage.getItem('ss_active_project'),
  );
  const [theme, setTheme] = useState<'dark' | 'light'>(() => {
    const saved = localStorage.getItem('ss_theme');
    return saved === 'light' ? 'light' : 'dark';
  });

  useEffect(() => {
    const root = document.documentElement;
    if (theme === 'dark') {
      root.classList.add('dark');
    } else {
      root.classList.remove('dark');
    }
    localStorage.setItem('ss_theme', theme);
  }, [theme]);

  const toggleTheme = useCallback(() => {
    setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'));
  }, []);

  const setActiveProjectId = useCallback((id: string) => {
    setActiveProjectIdState(id);
    localStorage.setItem('ss_active_project', id);
  }, []);

  const refreshProjects = useCallback(async (): Promise<Project[]> => {
    const list = await apiRequest<Project[]>('/projects');
    setProjects(list);
    setActiveProjectIdState((prev) => {
      if (prev && list.some((p) => p.id === prev)) return prev;
      const fallback = list[0]?.id ?? null;
      if (fallback) localStorage.setItem('ss_active_project', fallback);
      return fallback;
    });
    return list;
  }, []);

  const refreshUser = useCallback(async (): Promise<UserProfile | null> => {
    try {
      const profile = await apiRequest<UserProfile>('/auth/me');
      setUser(profile);
      await refreshProjects();
      return profile;
    } catch {
      setUser(null);
      setProjects([]);
      return null;
    } finally {
      setAuthLoading(false);
    }
  }, [refreshProjects]);

  useEffect(() => {
    void (async () => {
      await ensureCsrfCookie();
      await refreshUser();
    })();
  }, [refreshUser]);

  const logout = useCallback(async () => {
    try {
      await apiRequest<void>('/auth/logout', { method: 'POST' });
    } finally {
      setUser(null);
      setProjects([]);
      setActiveProjectIdState(null);
      localStorage.removeItem('ss_active_project');
    }
  }, []);

  const activeProject = projects.find((p) => p.id === activeProjectId) ?? projects[0] ?? null;

  return (
    <AppContext.Provider
      value={{
        user,
        authLoading,
        projects,
        activeProject,
        setActiveProjectId,
        refreshProjects,
        refreshUser,
        logout,
        theme,
        toggleTheme,
      }}
    >
      {children}
    </AppContext.Provider>
  );
}

export function useApp(): AppContextValue {
  const ctx = useContext(AppContext);
  if (!ctx) throw new Error('useApp must be used inside AppProvider');
  return ctx;
}
