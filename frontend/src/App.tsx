import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AppProvider, useApp } from './lib/context';
import { AppShell } from './components/AppShell';
import { Spinner } from './components/Ui';
import { LoginPage } from './pages/LoginPage';
import { DashboardPage } from './pages/DashboardPage';
import { ProjectOverviewPage } from './pages/ProjectOverviewPage';
import { ConnectionsPage } from './pages/ConnectionsPage';
import { WorkbenchPage } from './pages/WorkbenchPage';
import { AnalysisReportPage } from './pages/AnalysisReportPage';
import { ApprovalsPage } from './pages/ApprovalsPage';
import { HistoryPage } from './pages/HistoryPage';
import { SettingsPage } from './pages/SettingsPage';

function ProtectedLayout() {
  const { user, authLoading } = useApp();
  if (authLoading) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-zinc-50 dark:bg-zinc-950">
        <Spinner label="Loading SchemaSentry AI..." />
      </div>
    );
  }
  if (!user) {
    return <Navigate to="/login" replace />;
  }
  return (
    <AppShell>
      <Routes>
        <Route path="/" element={<DashboardPage />} />
        <Route path="/projects" element={<ProjectOverviewPage />} />
        <Route path="/connections" element={<ConnectionsPage />} />
        <Route path="/workbench" element={<WorkbenchPage />} />
        <Route path="/workbench/:migrationId" element={<WorkbenchPage />} />
        <Route path="/analysis/:jobId" element={<AnalysisReportPage />} />
        <Route path="/approvals" element={<ApprovalsPage />} />
        <Route path="/history" element={<HistoryPage />} />
        <Route path="/settings" element={<SettingsPage />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </AppShell>
  );
}

export default function App() {
  return (
    <AppProvider>
      <BrowserRouter>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/*" element={<ProtectedLayout />} />
        </Routes>
      </BrowserRouter>
    </AppProvider>
  );
}
