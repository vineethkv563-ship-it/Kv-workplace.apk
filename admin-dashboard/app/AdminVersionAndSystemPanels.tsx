'use client';

import React, { useState } from 'react';

export interface AppVersionRecord {
  id: string;
  version_name: string;
  version_code: number;
  release_date: string;
  release_title: string;
  new_features: string[];
  bug_fixes: string[];
  performance_improvements: string[];
  security_updates: string[];
  update_instructions: string;
  update_type: 'OPTIONAL' | 'MANDATORY';
  min_supported_version: string;
  distribution_channel: string;
  update_url: string;
  publication_status: 'DRAFT' | 'PUBLISHED' | 'WITHDRAWN';
  published_by_code?: string | null;
  published_at?: string | null;
  created_at: string;
}

export interface DeviceVersionReport {
  employee_code: string;
  device_model: string;
  android_version: string;
  installed_version: string;
  last_checked_at: string;
}

export interface DeploymentRecord {
  id: string;
  component: 'BACKEND_API' | 'ADMIN_PORTAL' | 'DATABASE_SCHEMA';
  previous_version: string;
  current_version: string;
  schema_version: string;
  environment: string;
  deployment_status: 'SUCCESS' | 'FAILED' | 'ROLLED_BACK';
  notes: string;
  deployed_by_code: string;
  deployed_at: string;
}

export interface ReleaseAuditRecord {
  id: string;
  actor_code: string;
  actor_role: string;
  action: string;
  target_component: string;
  target_version: string;
  details: string;
  created_at: string;
}

export interface ProtectedSystemInfo {
  environment: string;
  serverTimeUtc: string;
  uptimeSeconds: number;
  versions: {
    backendApiVersion: string;
    backendPreviousVersion: string;
    adminPortalVersion: string;
    adminPortalPreviousVersion: string;
    databaseSchemaVersion: string;
    latestDeploymentDate: string;
    currentDeploymentStatus: string;
  };
  services: {
    backendService: string;
    apiHealth: string;
    databaseHealth: string;
    databaseLatencyMs: number;
    otpSmsService: string;
    pushNotificationService: string;
    backgroundSlaAndMovementJob: string;
  };
  deployments: DeploymentRecord[];
  releaseAuditLogs: ReleaseAuditRecord[];
}

interface AppUpdatesPanelProps {
  versions: AppVersionRecord[];
  installedDevices: DeviceVersionReport[];
  onCreateVersion: (payload: Record<string, unknown>) => Promise<void>;
  onPublishVersion: (id: string) => Promise<void>;
  onWithdrawVersion: (id: string) => Promise<void>;
}

export function AdminAppUpdatesPanel({
  versions,
  installedDevices,
  onCreateVersion,
  onPublishVersion,
  onWithdrawVersion,
}: AppUpdatesPanelProps) {
  const [versionName, setVersionName] = useState('1.1.0');
  const [releaseDate, setReleaseDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [releaseTitle, setReleaseTitle] = useState('');
  const [updateType, setUpdateType] = useState<'OPTIONAL' | 'MANDATORY'>('OPTIONAL');
  const [minSupportedVersion, setMinSupportedVersion] = useState('1.0.0');
  const [updateUrl, setUpdateUrl] = useState(
    'https://play.google.com/store/apps/details?id=com.aistudio.kvworkplace.mrxqzt',
  );
  const [newFeatures, setNewFeatures] = useState('');
  const [bugFixes, setBugFixes] = useState('');
  const [performanceImprovements, setPerformanceImprovements] = useState('');
  const [securityUpdates, setSecurityUpdates] = useState('');
  const [updateInstructions, setUpdateInstructions] = useState(
    'Update via Google Play Store or your organization managed app store.',
  );
  const [publishImmediately, setPublishImmediately] = useState(false);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    await onCreateVersion({
      versionName,
      releaseDate,
      releaseTitle,
      updateType,
      minSupportedVersion,
      updateUrl,
      newFeatures,
      bugFixes,
      performanceImprovements,
      securityUpdates,
      updateInstructions,
      publishImmediately,
    });
    setReleaseTitle('');
    setNewFeatures('');
    setBugFixes('');
    setPerformanceImprovements('');
    setSecurityUpdates('');
  }

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-2xl font-bold">APP VERSION &amp; UPDATE MANAGEMENT</h2>
        <p className="text-sm text-slate-600 mt-1">
          Create, publish, or withdraw mobile update notices. Mobile users only see an update section when a newer
          published version exists.
        </p>
        <div className="mt-3 rounded-xl bg-amber-50 border border-amber-200 px-4 py-3 text-xs text-amber-900">
          <strong>Release Distribution Note:</strong> Publishing an update notice informs mobile users and enforces
          minimum supported versions. Actual Android application binaries must be built, signed, and released through
          Google Play or your managed enterprise app store.
        </div>
      </div>

      <form onSubmit={handleSubmit} className="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
        <h3 className="font-semibold text-base">Create New Mobile Version Record</h3>
        <div className="grid grid-cols-1 md:grid-cols-4 gap-3">
          <input
            required
            placeholder="Version (e.g. 1.2.0)"
            value={versionName}
            onChange={(e) => setVersionName(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono"
          />
          <input
            type="date"
            value={releaseDate}
            onChange={(e) => setReleaseDate(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
          />
          <select
            value={updateType}
            onChange={(e) => setUpdateType(e.target.value as 'OPTIONAL' | 'MANDATORY')}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="OPTIONAL">Optional Update</option>
            <option value="MANDATORY">Mandatory Update</option>
          </select>
          <input
            required
            placeholder="Min Supported (e.g. 1.0.0)"
            value={minSupportedVersion}
            onChange={(e) => setMinSupportedVersion(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono"
          />
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
          <input
            required
            placeholder="Release Title (e.g. Complaint SLA & Notification Stability Release)"
            value={releaseTitle}
            onChange={(e) => setReleaseTitle(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
          />
          <input
            required
            placeholder="Verified Google Play / HTTPS Store URL"
            value={updateUrl}
            onChange={(e) => setUpdateUrl(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono"
          />
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
          <textarea
            rows={3}
            placeholder="New Features (one per line)"
            value={newFeatures}
            onChange={(e) => setNewFeatures(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
          />
          <textarea
            rows={3}
            placeholder="Bug Fixes (one per line)"
            value={bugFixes}
            onChange={(e) => setBugFixes(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
          />
          <textarea
            rows={3}
            placeholder="Performance Improvements (one per line)"
            value={performanceImprovements}
            onChange={(e) => setPerformanceImprovements(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
          />
          <textarea
            rows={3}
            placeholder="Security Updates (one per line)"
            value={securityUpdates}
            onChange={(e) => setSecurityUpdates(e.target.value)}
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
          />
        </div>

        <input
          placeholder="Update Instructions"
          value={updateInstructions}
          onChange={(e) => setUpdateInstructions(e.target.value)}
          className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm"
        />

        <div className="flex flex-wrap items-center justify-between gap-3">
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={publishImmediately}
              onChange={(e) => setPublishImmediately(e.target.checked)}
            />
            Publish immediately to mobile clients
          </label>
          <button
            type="submit"
            className="rounded-xl bg-blue-600 hover:bg-blue-500 text-white px-5 py-2.5 text-sm font-semibold"
          >
            Save Version Record
          </button>
        </div>
      </form>

      {/* Update History */}
      <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
        <h3 className="font-semibold text-base mb-3">Published &amp; Historical App Releases</h3>
        <table className="w-full text-sm text-left">
          <thead className="text-xs font-mono text-slate-500 border-b">
            <tr>
              <th className="py-2 pr-4">Version</th>
              <th className="py-2 pr-4">Title &amp; Notes</th>
              <th className="py-2 pr-4">Type / Min</th>
              <th className="py-2 pr-4">Status</th>
              <th className="py-2 pr-4">Published By</th>
              <th className="py-2">Actions</th>
            </tr>
          </thead>
          <tbody>
            {versions.map((v) => (
              <tr key={v.id} className="border-b last:border-0 align-top">
                <td className="py-3 pr-4 font-mono font-semibold">
                  v{v.version_name}
                  <div className="text-[11px] text-slate-500">{String(v.release_date).slice(0, 10)}</div>
                </td>
                <td className="py-3 pr-4">
                  <div className="font-semibold">{v.release_title}</div>
                  <div className="text-xs text-slate-600 mt-1 space-y-0.5">
                    {v.new_features?.length > 0 && <div>Features: {v.new_features.join('; ')}</div>}
                    {v.bug_fixes?.length > 0 && <div>Bug Fixes: {v.bug_fixes.join('; ')}</div>}
                    {v.performance_improvements?.length > 0 && (
                      <div>Performance: {v.performance_improvements.join('; ')}</div>
                    )}
                    {v.security_updates?.length > 0 && <div>Security: {v.security_updates.join('; ')}</div>}
                  </div>
                </td>
                <td className="py-3 pr-4 font-mono text-xs">
                  <div>{v.update_type}</div>
                  <div className="text-slate-500">Min: v{v.min_supported_version}</div>
                </td>
                <td className="py-3 pr-4">
                  <span
                    className={`px-2 py-0.5 rounded-full text-xs font-semibold ${
                      v.publication_status === 'PUBLISHED'
                        ? 'bg-emerald-100 text-emerald-800'
                        : v.publication_status === 'WITHDRAWN'
                          ? 'bg-rose-100 text-rose-800'
                          : 'bg-slate-100 text-slate-700'
                    }`}
                  >
                    {v.publication_status}
                  </span>
                </td>
                <td className="py-3 pr-4 text-xs text-slate-600">{v.published_by_code || '—'}</td>
                <td className="py-3 flex gap-2">
                  {v.publication_status !== 'PUBLISHED' && (
                    <button
                      onClick={() => void onPublishVersion(v.id)}
                      className="rounded-lg bg-emerald-600 text-white px-2.5 py-1 text-xs font-semibold"
                    >
                      Publish
                    </button>
                  )}
                  {v.publication_status === 'PUBLISHED' && (
                    <button
                      onClick={() => void onWithdrawVersion(v.id)}
                      className="rounded-lg bg-rose-600 text-white px-2.5 py-1 text-xs font-semibold"
                    >
                      Withdraw
                    </button>
                  )}
                </td>
              </tr>
            ))}
            {versions.length === 0 && (
              <tr>
                <td colSpan={6} className="py-6 text-center text-slate-500">
                  No app updates created yet. Mobile users will not see any update banner until an update is published.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      {/* Installed Device Versions */}
      <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
        <h3 className="font-semibold text-base mb-3">Installed App Versions Across Fleet Devices</h3>
        <table className="w-full text-sm text-left">
          <thead className="text-xs font-mono text-slate-500 border-b">
            <tr>
              <th className="py-2 pr-4">Staff ID</th>
              <th className="py-2 pr-4">Device Model</th>
              <th className="py-2 pr-4">OS</th>
              <th className="py-2 pr-4">Installed Version</th>
              <th className="py-2">Last Checked</th>
            </tr>
          </thead>
          <tbody>
            {installedDevices.map((d, idx) => (
              <tr key={`${d.employee_code}_${idx}`} className="border-b last:border-0">
                <td className="py-2 pr-4 font-mono">{d.employee_code}</td>
                <td className="py-2 pr-4">{d.device_model}</td>
                <td className="py-2 pr-4">{d.android_version}</td>
                <td className="py-2 pr-4 font-mono font-semibold">v{d.installed_version}</td>
                <td className="py-2 text-xs text-slate-500">{new Date(d.last_checked_at).toLocaleString()}</td>
              </tr>
            ))}
            {installedDevices.length === 0 && (
              <tr>
                <td colSpan={5} className="py-4 text-center text-slate-500">
                  Device version reports will appear automatically as staff open the mobile app.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}

interface SystemInfoPanelProps {
  systemInfo: ProtectedSystemInfo | null;
  onRefreshSystemInfo: () => Promise<void>;
  onRecordDeployment: (payload: Record<string, unknown>) => Promise<void>;
  onRollbackDeployment: (deploymentId: string, reason: string) => Promise<void>;
}

export function AdminSystemInfoPanel({
  systemInfo,
  onRefreshSystemInfo,
  onRecordDeployment,
  onRollbackDeployment,
}: SystemInfoPanelProps) {
  const [component, setComponent] = useState<'BACKEND_API' | 'ADMIN_PORTAL' | 'DATABASE_SCHEMA'>('BACKEND_API');
  const [currentVersion, setCurrentVersion] = useState('1.1.0');
  const [environment, setEnvironment] = useState<'development' | 'staging' | 'production'>('production');
  const [notes, setNotes] = useState('');

  async function handleRecord(e: React.FormEvent) {
    e.preventDefault();
    await onRecordDeployment({ component, currentVersion, environment, notes, deploymentStatus: 'SUCCESS' });
    setNotes('');
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-2xl font-bold">SYSTEM INFORMATION &amp; API MANAGEMENT</h2>
          <p className="text-sm text-slate-600 mt-1">
            Protected Admin-only technical panel. Secret keys, passwords, and raw tokens are never exposed in the
            browser. Access is logged for security auditing.
          </p>
        </div>
        <button
          onClick={() => void onRefreshSystemInfo()}
          className="rounded-xl bg-slate-900 text-white px-4 py-2 text-xs font-semibold"
        >
          Refresh Live Health
        </button>
      </div>

      {systemInfo && (
        <>
          {/* SYSTEM VERSION */}
          <div className="bg-white rounded-2xl border border-slate-200 p-5">
            <h3 className="font-semibold text-base mb-3">SYSTEM VERSION</h3>
            <div className="grid grid-cols-2 md:grid-cols-3 lg:grid-cols-6 gap-3">
              {[
                ['Admin Web Portal', `v${systemInfo.versions.adminPortalVersion}`],
                ['Backend API', `v${systemInfo.versions.backendApiVersion}`],
                ['DB Schema', `v${systemInfo.versions.databaseSchemaVersion}`],
                ['Previous Backend', `v${systemInfo.versions.backendPreviousVersion}`],
                ['Deploy Status', systemInfo.versions.currentDeploymentStatus],
                ['Environment', systemInfo.environment.toUpperCase()],
              ].map(([label, val]) => (
                <div key={label} className="rounded-xl bg-slate-50 border border-slate-200 p-3">
                  <p className="text-[11px] font-mono text-slate-500 uppercase">{label}</p>
                  <p className="text-sm font-bold font-mono mt-1 text-slate-900">{val}</p>
                </div>
              ))}
            </div>
            <p className="text-xs text-slate-500 mt-3">
              Latest Deployment Date: {new Date(systemInfo.versions.latestDeploymentDate).toLocaleString()} • Server
              Uptime: {Math.floor(systemInfo.uptimeSeconds / 60)} min
            </p>
          </div>

          {/* LIVE SERVICE & INTEGRATION HEALTH */}
          <div className="bg-white rounded-2xl border border-slate-200 p-5">
            <h3 className="font-semibold text-base mb-3">Backend Services &amp; Integration Health</h3>
            <div className="grid grid-cols-1 md:grid-cols-3 gap-3 text-sm">
              <div className="rounded-xl border border-slate-200 p-3">
                <div className="text-xs font-mono text-slate-500">API &amp; BACKEND SERVICE</div>
                <div className="font-semibold text-emerald-700 mt-1">
                  {systemInfo.services.backendService} • {systemInfo.services.apiHealth}
                </div>
              </div>
              <div className="rounded-xl border border-slate-200 p-3">
                <div className="text-xs font-mono text-slate-500">DATABASE CONNECTION</div>
                <div className="font-semibold text-emerald-700 mt-1">
                  {systemInfo.services.databaseHealth} ({systemInfo.services.databaseLatencyMs} ms)
                </div>
              </div>
              <div className="rounded-xl border border-slate-200 p-3">
                <div className="text-xs font-mono text-slate-500">BACKGROUND SLA &amp; MOVEMENT JOB</div>
                <div className="font-semibold text-blue-700 mt-1">
                  {systemInfo.services.backgroundSlaAndMovementJob}
                </div>
              </div>
              <div className="rounded-xl border border-slate-200 p-3">
                <div className="text-xs font-mono text-slate-500">OTP SMS GATEWAY</div>
                <div className="font-semibold text-slate-800 mt-1">{systemInfo.services.otpSmsService}</div>
              </div>
              <div className="rounded-xl border border-slate-200 p-3">
                <div className="text-xs font-mono text-slate-500">PUSH NOTIFICATION SERVICE</div>
                <div className="font-semibold text-slate-800 mt-1">
                  {systemInfo.services.pushNotificationService}
                </div>
              </div>
            </div>
          </div>

          {/* RECORD DEPLOYMENT */}
          <form onSubmit={handleRecord} className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
            <h3 className="font-semibold text-base">Record Backend / Admin Portal / Migration Deployment</h3>
            <div className="grid grid-cols-1 md:grid-cols-4 gap-3">
              <select
                value={component}
                onChange={(e) =>
                  setComponent(e.target.value as 'BACKEND_API' | 'ADMIN_PORTAL' | 'DATABASE_SCHEMA')
                }
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="BACKEND_API">Backend API</option>
                <option value="ADMIN_PORTAL">Admin Web Portal</option>
                <option value="DATABASE_SCHEMA">Database Schema</option>
              </select>
              <input
                required
                placeholder="Deployed Version (e.g. 1.1.0)"
                value={currentVersion}
                onChange={(e) => setCurrentVersion(e.target.value)}
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono"
              />
              <select
                value={environment}
                onChange={(e) => setEnvironment(e.target.value as 'development' | 'staging' | 'production')}
                className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
              >
                <option value="development">Development</option>
                <option value="staging">Staging</option>
                <option value="production">Production</option>
              </select>
              <button
                type="submit"
                className="rounded-xl bg-blue-600 text-white px-4 py-2 text-sm font-semibold"
              >
                Log Deployment
              </button>
            </div>
            <input
              placeholder="Deployment notes & backup confirmation (e.g. Verified pg_dump backup, zero data loss)"
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm"
            />
          </form>

          {/* DEPLOYMENT HISTORY WITH ROLLBACK */}
          <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
            <h3 className="font-semibold text-base mb-3">Deployment History &amp; Controlled Rollback</h3>
            <table className="w-full text-sm text-left">
              <thead className="text-xs font-mono text-slate-500 border-b">
                <tr>
                  <th className="py-2 pr-4">Component</th>
                  <th className="py-2 pr-4">Transition</th>
                  <th className="py-2 pr-4">Env</th>
                  <th className="py-2 pr-4">Status</th>
                  <th className="py-2 pr-4">By / Date</th>
                  <th className="py-2">Rollback</th>
                </tr>
              </thead>
              <tbody>
                {systemInfo.deployments.map((d) => (
                  <tr key={d.id} className="border-b last:border-0">
                    <td className="py-2.5 pr-4 font-mono font-semibold">{d.component}</td>
                    <td className="py-2.5 pr-4 font-mono">
                      v{d.previous_version} → v{d.current_version}
                    </td>
                    <td className="py-2.5 pr-4 uppercase text-xs">{d.environment}</td>
                    <td className="py-2.5 pr-4 font-semibold text-xs">{d.deployment_status}</td>
                    <td className="py-2.5 pr-4 text-xs text-slate-600">
                      {d.deployed_by_code} • {new Date(d.deployed_at).toLocaleString()}
                      {d.notes && <div className="text-slate-500">{d.notes}</div>}
                    </td>
                    <td className="py-2.5">
                      {d.deployment_status !== 'ROLLED_BACK' && (
                        <button
                          onClick={() =>
                            void onRollbackDeployment(d.id, `Admin initiated rollback from v${d.current_version}`)
                          }
                          className="rounded-lg border border-rose-300 text-rose-700 hover:bg-rose-50 px-2.5 py-1 text-xs font-semibold"
                        >
                          Rollback to v{d.previous_version}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {/* RELEASE & TECHNICAL ACCESS AUDIT LOGS */}
          <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
            <h3 className="font-semibold text-base mb-3">Release &amp; Technical Access Audit History</h3>
            <table className="w-full text-xs text-left">
              <thead className="font-mono text-slate-500 border-b">
                <tr>
                  <th className="py-2 pr-4">Timestamp</th>
                  <th className="py-2 pr-4">Actor</th>
                  <th className="py-2 pr-4">Action</th>
                  <th className="py-2 pr-4">Target</th>
                  <th className="py-2">Details</th>
                </tr>
              </thead>
              <tbody>
                {systemInfo.releaseAuditLogs.map((log) => (
                  <tr key={log.id} className="border-b last:border-0">
                    <td className="py-2 pr-4">{new Date(log.created_at).toLocaleString()}</td>
                    <td className="py-2 pr-4 font-mono">{log.actor_code}</td>
                    <td className="py-2 pr-4 font-mono font-semibold">{log.action}</td>
                    <td className="py-2 pr-4 font-mono">
                      {log.target_component} {log.target_version && `v${log.target_version}`}
                    </td>
                    <td className="py-2 text-slate-600">{log.details}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}
