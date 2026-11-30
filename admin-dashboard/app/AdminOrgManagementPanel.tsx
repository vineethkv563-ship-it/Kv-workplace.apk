'use client';

import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AdminOrgSetupWizard,
  CompanyLogoPreviewCard,
  OrgWizardDepartment,
  OrgWizardPayload,
  OrgWizardShift,
  resolveSafePublicLogoSrc,
} from './AdminOrgSetupWizard';

export interface OrganizationMetadataRecord {
  id: string;
  companyId: string;
  companyCode: string;
  companyName: string;
  companyLogo: string;
  companyStatus: 'ACTIVE' | 'INACTIVE';
  isActive: boolean;
  address?: string;
  contactPhone?: string;
  employeeCount?: number;
  activeDeviceCount?: number;
  shiftCount?: number;
  departmentCount?: number;
  defaultShifts?: OrgWizardShift[];
  departments?: OrgWizardDepartment[];
  createdAt?: string;
  updatedAt?: string;
}

interface AdminOrgManagementPanelProps {
  token: string;
  apiBaseUrl: string;
  apiFetch: (path: string, token: string, init?: RequestInit) => Promise<any>;
  onBanner: (msg: string) => void;
}


export function AdminOrgManagementPanel({
  token,
  apiBaseUrl,
  apiFetch,
  onBanner,
}: AdminOrgManagementPanelProps) {
  const [organizations, setOrganizations] = useState<OrganizationMetadataRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [forbidden, setForbidden] = useState(false);
  const [error, setError] = useState('');
  const [search, setSearch] = useState('');
  const [showWizard, setShowWizard] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [togglingId, setTogglingId] = useState<string | null>(null);
  const [brokenLogoIds, setBrokenLogoIds] = useState<Record<string, boolean>>({});

  // Edit Logo Modal State
  const [editingLogoOrg, setEditingLogoOrg] = useState<OrganizationMetadataRecord | null>(null);
  const [editLogoBase64, setEditLogoBase64] = useState('');
  const [editLogoFileName, setEditLogoFileName] = useState('');
  const [editLogoUrl, setEditLogoUrl] = useState('');
  const [editLogoCleared, setEditLogoCleared] = useState(false);
  const [editLogoError, setEditLogoError] = useState('');
  const [savingLogo, setSavingLogo] = useState(false);
  const editFileInputRef = useRef<HTMLInputElement | null>(null);

  const loadOrganizations = useCallback(async () => {
    setLoading(true);
    setError('');
    setForbidden(false);
    try {
      const res = await apiFetch('/api/v1/admin/organizations', token);
      setOrganizations(Array.isArray(res?.organizations) ? res.organizations : []);
    } catch (err: any) {
      const msg = String(err?.message || 'Unable to load organizations.');
      if (msg.toLowerCase().includes('forbidden') || msg.toLowerCase().includes('super admin')) {
        setForbidden(true);
      } else {
        setError(msg);
      }
    } finally {
      setLoading(false);
    }
  }, [apiFetch, token]);

  useEffect(() => {
    loadOrganizations();
  }, [loadOrganizations]);

  async function handleCompleteWizard(payload: OrgWizardPayload) {
    setSubmitting(true);
    setError('');
    try {
      const res = await apiFetch('/api/v1/admin/organizations', token, {
        method: 'POST',
        body: JSON.stringify(payload),
      });
      const created = res?.organization as OrganizationMetadataRecord | undefined;
      onBanner(
        created
          ? `Provisioned "${created.companyName}" (${created.companyCode}) with ${payload.defaultShifts.length} shift(s) and ${payload.departments.length} department(s).`
          : 'Organization provisioned.',
      );
      setShowWizard(false);
      await loadOrganizations();
    } catch (err: any) {
      setError(String(err?.message || 'Failed to create organization.'));
    } finally {
      setSubmitting(false);
    }
  }

  async function handleToggleActive(org: OrganizationMetadataRecord) {
    setTogglingId(org.companyId);
    setError('');
    try {
      const nextActive = !org.isActive;
      await apiFetch(`/api/v1/admin/organizations/${encodeURIComponent(org.companyId)}/status`, token, {
        method: 'PATCH',
        body: JSON.stringify({ isActive: nextActive }),
      });
      setOrganizations((prev) =>
        prev.map((item) =>
          item.companyId === org.companyId
            ? {
                ...item,
                isActive: nextActive,
                companyStatus: nextActive ? 'ACTIVE' : 'INACTIVE',
              }
            : item,
        ),
      );
      onBanner(
        `${org.companyName} (${org.companyCode}) is now ${nextActive ? 'ACTIVE' : 'INACTIVE'}.`,
      );
    } catch (err: any) {
      setError(String(err?.message || 'Failed to update company status.'));
    } finally {
      setTogglingId(null);
    }
  }

  function openEditLogoModal(org: OrganizationMetadataRecord) {
    setEditingLogoOrg(org);
    setEditLogoBase64('');
    setEditLogoFileName('');
    setEditLogoUrl(org.companyLogo?.startsWith('https://') ? org.companyLogo : '');
    setEditLogoCleared(false);
    setEditLogoError('');
  }

  function closeEditLogoModal() {
    if (savingLogo) return;
    setEditingLogoOrg(null);
    setEditLogoBase64('');
    setEditLogoFileName('');
    setEditLogoUrl('');
    setEditLogoCleared(false);
    setEditLogoError('');
  }

  function handleEditLogoFileChange(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
      setEditLogoError('Logo must be a JPEG, PNG, or WebP image.');
      return;
    }
    if (file.size > 5 * 1024 * 1024) {
      setEditLogoError('Logo file must be under 5 MB.');
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        setEditLogoBase64(reader.result);
        setEditLogoFileName(file.name);
        setEditLogoUrl('');
        setEditLogoCleared(false);
        setEditLogoError('');
      }
    };
    reader.readAsDataURL(file);
  }

  function handleClearEditLogo() {
    setEditLogoBase64('');
    setEditLogoFileName('');
    setEditLogoUrl('');
    setEditLogoCleared(true);
    setEditLogoError('');
    if (editFileInputRef.current) {
      editFileInputRef.current.value = '';
    }
  }

  async function handleSaveEditedLogo() {
    if (!editingLogoOrg) return;
    setEditLogoError('');

    const payload: { logoBase64?: string; logoUrl?: string } = {};
    if (editLogoBase64) {
      payload.logoBase64 = editLogoBase64;
    } else if (editLogoCleared && !editLogoUrl.trim()) {
      payload.logoUrl = '';
    } else if (editLogoUrl.trim()) {
      const checked = resolveSafePublicLogoSrc(editLogoUrl, apiBaseUrl);
      if (checked.invalidUrl) {
        setEditLogoError('Logo URL must be a valid public https:// image URL.');
        return;
      }
      payload.logoUrl = editLogoUrl.trim();
    } else {
      closeEditLogoModal();
      return;
    }

    setSavingLogo(true);
    try {
      const res = await apiFetch(
        `/api/v1/admin/organizations/${encodeURIComponent(editingLogoOrg.companyId)}`,
        token,
        {
          method: 'PUT',
          body: JSON.stringify(payload),
        },
      );
      const updatedLogo =
        typeof res?.organization?.companyLogo === 'string'
          ? res.organization.companyLogo
          : payload.logoUrl ?? editingLogoOrg.companyLogo;

      setOrganizations((prev) =>
        prev.map((item) =>
          item.companyId === editingLogoOrg.companyId
            ? { ...item, companyLogo: updatedLogo }
            : item,
        ),
      );
      setBrokenLogoIds((prev) => {
        const next = { ...prev };
        delete next[editingLogoOrg.companyId];
        return next;
      });
      onBanner(
        updatedLogo
          ? `Updated company logo for ${editingLogoOrg.companyName}.`
          : `Cleared company logo for ${editingLogoOrg.companyName}.`,
      );
      setEditingLogoOrg(null);
    } catch (err: any) {
      setEditLogoError(String(err?.message || 'Failed to update company logo.'));
    } finally {
      setSavingLogo(false);
    }
  }

  const filteredOrgs = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return organizations;
    return organizations.filter((o) =>
      `${o.companyName} ${o.companyCode} ${o.address || ''}`.toLowerCase().includes(q),
    );
  }, [organizations, search]);

  const activeCount = useMemo(
    () => organizations.filter((o) => o.isActive).length,
    [organizations],
  );

  if (forbidden) {
    return (
      <section className="rounded-2xl bg-white p-8 border border-slate-200 shadow-sm max-w-2xl">
        <p className="text-xs font-mono uppercase tracking-widest text-rose-600">Access Restricted</p>
        <h2 className="text-xl font-bold text-slate-900 mt-1">Super Admin Access Required</h2>
        <p className="text-sm text-slate-600 mt-2">
          Only Super Admin accounts can list all tenant organizations, launch the setup wizard,
          upload company logos, or toggle company active status.
        </p>
      </section>
    );
  }

  return (
    <section className="space-y-6">
      {/* Header Summary */}
      <div className="rounded-2xl bg-slate-950 text-slate-100 p-6 shadow-sm flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <p className="text-xs font-mono uppercase tracking-widest text-blue-400">
            SUPER ADMIN • MULTI-COMPANY REGISTRY
          </p>
          <h2 className="text-2xl font-bold mt-1">Organization Management</h2>
          <p className="text-sm text-slate-400 mt-1">
            {organizations.length} total companies • {activeCount} active •{' '}
            {organizations.length - activeCount} inactive
          </p>
        </div>
        <div className="flex flex-wrap gap-2 self-start md:self-auto">
          <button
            type="button"
            onClick={() => setShowWizard((prev) => !prev)}
            className="rounded-xl bg-blue-600 hover:bg-blue-500 px-4 py-2.5 text-sm font-semibold text-white transition"
          >
            {showWizard ? 'Close Setup Wizard' : '+ New Organization Wizard'}
          </button>
          <button
            type="button"
            onClick={loadOrganizations}
            disabled={loading}
            className="rounded-xl border border-slate-700 bg-slate-900 hover:bg-slate-800 px-4 py-2.5 text-sm font-medium text-slate-100 transition"
          >
            {loading ? 'Refreshing...' : 'Refresh Registry'}
          </button>
        </div>
      </div>

      {error && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      {/* 4-Step Guided Organization Setup Wizard */}
      {showWizard && (
        <AdminOrgSetupWizard
          apiBaseUrl={apiBaseUrl}
          submitting={submitting}
          onCancel={() => setShowWizard(false)}
          onComplete={handleCompleteWizard}
        />
      )}

      {/* Existing Companies Table */}
      <div className="rounded-2xl bg-white border border-slate-200 shadow-sm overflow-hidden">
        <div className="p-5 border-b border-slate-200 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div>
            <h3 className="text-lg font-bold text-slate-900">Registered Companies</h3>
            <p className="text-xs text-slate-500">
              Toggle active status to enable or immediately suspend company verification and bound devices.
            </p>
          </div>
          <input
            type="search"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Filter by name or code..."
            className="rounded-xl border border-slate-300 px-3.5 py-2 text-sm sm:w-64"
          />
        </div>

        {loading && organizations.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">Loading organizations...</div>
        ) : filteredOrgs.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">
            No registered companies match your filter.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="bg-slate-50 text-xs uppercase tracking-wider text-slate-500 border-b border-slate-200">
                <tr>
                  <th className="px-5 py-3">Company</th>
                  <th className="px-5 py-3">Company Code</th>
                  <th className="px-5 py-3">Setup &amp; Roster</th>
                  <th className="px-5 py-3">Status</th>
                  <th className="px-5 py-3 text-right">Active Toggle</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {filteredOrgs.map((org) => {
                  const logoResolved = resolveSafePublicLogoSrc(org.companyLogo, apiBaseUrl);
                  const logoSrc = brokenLogoIds[org.companyId] ? null : logoResolved.src;
                  const initials = org.companyName
                    .split(' ')
                    .filter(Boolean)
                    .slice(0, 2)
                    .map((w) => w[0].toUpperCase())
                    .join('');
                  const isUpdating = togglingId === org.companyId;
                  const shiftCount = org.shiftCount ?? org.defaultShifts?.length ?? 0;
                  const deptCount = org.departmentCount ?? org.departments?.length ?? 0;
                  return (
                    <tr key={org.companyId} className="hover:bg-slate-50/70">
                      <td className="px-5 py-4">
                        <div className="flex items-center gap-3">
                          {logoSrc ? (
                            <img
                              src={logoSrc}
                              alt={`${org.companyName} logo`}
                              onError={() =>
                                setBrokenLogoIds((prev) => ({ ...prev, [org.companyId]: true }))
                              }
                              className="h-10 w-10 rounded-xl object-cover border border-slate-200 bg-white flex-shrink-0"
                            />
                          ) : (
                            <div className="h-10 w-10 rounded-xl bg-slate-900 text-blue-300 font-bold text-xs flex items-center justify-center flex-shrink-0">
                              {initials || 'CO'}
                            </div>
                          )}
                          <div>
                            <p className="font-semibold text-slate-900">{org.companyName}</p>
                            {org.address && (
                              <p className="text-xs text-slate-500">{org.address}</p>
                            )}
                          </div>
                        </div>
                      </td>
                      <td className="px-5 py-4 font-mono text-xs font-semibold text-blue-700">
                        {org.companyCode}
                      </td>
                      <td className="px-5 py-4 text-xs text-slate-600 space-y-0.5">
                        <div>
                          {org.employeeCount ?? 0} staff • {org.activeDeviceCount ?? 0} device(s)
                        </div>
                        {(shiftCount > 0 || deptCount > 0) && (
                          <div className="text-[11px] text-blue-700 font-medium">
                            {shiftCount} shift(s) • {deptCount} department(s)
                          </div>
                        )}
                      </td>
                      <td className="px-5 py-4">
                        <span
                          className={`inline-flex items-center rounded-full px-2.5 py-1 text-xs font-semibold ${
                            org.isActive
                              ? 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                              : 'bg-rose-50 text-rose-700 border border-rose-200'
                          }`}
                        >
                          {org.isActive ? 'ACTIVE' : 'INACTIVE'}
                        </span>
                      </td>
                      <td className="px-5 py-4 text-right">
                        <div className="inline-flex items-center justify-end gap-3">
                          <button
                            type="button"
                            onClick={() => openEditLogoModal(org)}
                            className="rounded-lg border border-slate-300 bg-white hover:bg-slate-100 px-2.5 py-1.5 text-xs font-semibold text-slate-700"
                          >
                            Edit Logo
                          </button>
                          <button
                            type="button"
                            role="switch"
                            aria-checked={org.isActive}
                            aria-label={`Toggle active status for ${org.companyName}`}
                            disabled={isUpdating}
                            onClick={() => handleToggleActive(org)}
                            className={`relative inline-flex h-7 w-12 items-center rounded-full transition ${
                              org.isActive ? 'bg-emerald-600' : 'bg-slate-300'
                            } ${isUpdating ? 'opacity-50 cursor-wait' : 'cursor-pointer'}`}
                          >
                            <span
                              className={`inline-block h-5 w-5 transform rounded-full bg-white shadow transition ${
                                org.isActive ? 'translate-x-6' : 'translate-x-1'
                              }`}
                            />
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* Edit Existing Company Logo Modal with Live Thumbnail Preview */}
      {editingLogoOrg && (() => {
        const effectiveLogoSource = editLogoBase64
          ? editLogoBase64
          : editLogoUrl.trim()
            ? editLogoUrl
            : editLogoCleared
              ? ''
              : editingLogoOrg.companyLogo || '';
        const editPreview = resolveSafePublicLogoSrc(effectiveLogoSource, apiBaseUrl);

        return (
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="edit-org-logo-title"
            className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/60 p-4"
          >
            <div className="w-full max-w-lg rounded-2xl bg-white border border-slate-200 shadow-xl overflow-hidden">
              <div className="bg-slate-950 text-slate-100 px-5 py-4 flex items-center justify-between gap-3">
                <div>
                  <p className="text-[11px] font-mono uppercase tracking-widest text-blue-400">
                    COMPANY BRANDING
                  </p>
                  <h3 id="edit-org-logo-title" className="text-base font-bold mt-0.5">
                    Update Logo • {editingLogoOrg.companyName}
                  </h3>
                </div>
                <button
                  type="button"
                  onClick={closeEditLogoModal}
                  disabled={savingLogo}
                  className="rounded-lg border border-slate-700 px-2.5 py-1 text-xs font-medium text-slate-300 hover:bg-slate-800"
                >
                  Close
                </button>
              </div>

              <div className="p-5 space-y-4">
                {editLogoError && (
                  <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-xs text-rose-700">
                    {editLogoError}
                  </div>
                )}

                <CompanyLogoPreviewCard
                  preview={editPreview}
                  companyName={editingLogoOrg.companyName}
                  fileName={editLogoFileName}
                  rawUrl={editLogoUrl}
                  hasCustomValue={Boolean(
                    editLogoBase64 ||
                      editLogoUrl.trim() ||
                      (!editLogoCleared && editingLogoOrg.companyLogo),
                  )}
                  onClear={handleClearEditLogo}
                />

                <label className="block space-y-1">
                  <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                    Upload Logo Image (PNG, JPG, WebP • Max 5 MB)
                  </span>
                  <input
                    ref={editFileInputRef}
                    type="file"
                    accept="image/png,image/jpeg,image/webp"
                    onChange={handleEditLogoFileChange}
                    className="w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-700"
                  />
                </label>

                <label className="block space-y-1">
                  <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                    Or Enter Logo HTTPS URL
                  </span>
                  <input
                    type="url"
                    value={editLogoUrl}
                    onChange={(e) => {
                      const next = e.target.value;
                      setEditLogoUrl(next);
                      setEditLogoError('');
                      if (next.trim()) {
                        setEditLogoBase64('');
                        setEditLogoFileName('');
                        setEditLogoCleared(false);
                        if (editFileInputRef.current) {
                          editFileInputRef.current.value = '';
                        }
                      }
                    }}
                    placeholder="https://example.com/logo.png"
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                  />
                </label>

                <div className="flex items-center justify-end gap-2 pt-2 border-t border-slate-200">
                  <button
                    type="button"
                    onClick={closeEditLogoModal}
                    disabled={savingLogo}
                    className="rounded-xl border border-slate-300 bg-white hover:bg-slate-50 px-4 py-2 text-sm font-semibold text-slate-700"
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    onClick={handleSaveEditedLogo}
                    disabled={savingLogo || editPreview.invalidUrl}
                    className="rounded-xl bg-blue-600 hover:bg-blue-500 disabled:opacity-50 px-4 py-2 text-sm font-semibold text-white"
                  >
                    {savingLogo ? 'Saving...' : 'Save Logo'}
                  </button>
                </div>
              </div>
            </div>
          </div>
        );
      })()}
    </section>
  );
}
