'use client';

import React, { useEffect, useRef, useState } from 'react';

export interface OrgWizardShift {
  code: string;
  displayName: string;
  startTime: string;
  endTime: string;
}

export interface OrgWizardDepartment {
  name: string;
  parentGroup: string;
  description: string;
  defaultShiftCode: string;
}

const SHIFT_PRESETS: OrgWizardShift[] = [
  { code: 'A', displayName: 'Morning Shift', startTime: '06:00', endTime: '14:00' },
  { code: 'B', displayName: 'Afternoon Shift', startTime: '14:00', endTime: '22:00' },
  { code: 'C', displayName: 'Night Shift', startTime: '22:00', endTime: '06:00' },
  { code: 'G', displayName: 'General Shift', startTime: '09:00', endTime: '18:00' },
];

const DEPARTMENT_PRESETS: OrgWizardDepartment[] = [
  {
    name: 'Housekeeping',
    parentGroup: 'Facility Operations',
    description: 'Floors, restrooms & workspace hygiene',
    defaultShiftCode: 'A',
  },
  {
    name: 'Facility Operations',
    parentGroup: 'Operations',
    description: 'Site supervision & shift dispatch',
    defaultShiftCode: 'A',
  },
  {
    name: 'Pantry & Hospitality',
    parentGroup: 'Workplace Services',
    description: 'Pantry, dining & break zones',
    defaultShiftCode: 'A',
  },
  {
    name: 'Security',
    parentGroup: 'Site Safety',
    description: 'Entry gates & visitor patrol',
    defaultShiftCode: 'B',
  },
  {
    name: 'Maintenance',
    parentGroup: 'Technical Services',
    description: 'Electrical, HVAC & repairs',
    defaultShiftCode: 'G',
  },
  {
    name: 'Administration',
    parentGroup: 'Corporate',
    description: 'HR, attendance & compliance',
    defaultShiftCode: 'G',
  },
];

const TIME_24H_REGEX = /^([01]\d|2[0-3]):([0-5]\d)$/;

function generateCompanyCode(name: string): string {
  const prefix =
    name
      .replace(/[^A-Za-z0-9]/g, '')
      .toUpperCase()
      .slice(0, 6) || 'ORG';
  const suffix = Math.random().toString(36).slice(2, 6).toUpperCase();
  return `${prefix}${suffix}`;
}

export interface ResolvedLogoPreview {
  src: string | null;
  invalidUrl: boolean;
  sourceKind: 'uploaded' | 'url' | 'stored' | 'none';
}

function isDisallowedLogoHost(rawHost: string): boolean {
  const host = rawHost.toLowerCase().replace(/^\[|\]$/g, '');
  if (!host) return true;
  if (
    host === 'localhost' ||
    host === '0.0.0.0' ||
    host === '::1' ||
    host.endsWith('.local') ||
    host.endsWith('.internal')
  ) {
    return true;
  }
  if (/^127\./.test(host) || /^10\./.test(host) || /^192\.168\./.test(host) || /^169\.254\./.test(host)) {
    return true;
  }
  const match172 = /^172\.(\d{1,3})\./.exec(host);
  if (match172) {
    const second = Number(match172[1]);
    if (second >= 16 && second <= 31) return true;
  }
  if (/^(fc|fd|fe80:)/i.test(host)) return true;
  if (!host.includes('.')) return true;
  return false;
}

export function resolveSafePublicLogoSrc(logo: string, apiBaseUrl: string): ResolvedLogoPreview {
  const trimmed = (logo || '').trim();
  if (!trimmed) {
    return { src: null, invalidUrl: false, sourceKind: 'none' };
  }
  if (/^data:image\/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$/i.test(trimmed)) {
    return { src: trimmed, invalidUrl: false, sourceKind: 'uploaded' };
  }
  if (trimmed.startsWith('/api/v1/uploads/')) {
    return {
      src: `${apiBaseUrl.replace(/\/$/, '')}${trimmed}`,
      invalidUrl: false,
      sourceKind: 'stored',
    };
  }
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'https:' || parsed.username || parsed.password) {
      return { src: null, invalidUrl: true, sourceKind: 'none' };
    }
    if (isDisallowedLogoHost(parsed.hostname)) {
      return { src: null, invalidUrl: true, sourceKind: 'none' };
    }
    return { src: parsed.toString(), invalidUrl: false, sourceKind: 'url' };
  } catch {
    return { src: null, invalidUrl: true, sourceKind: 'none' };
  }
}

export interface CompanyLogoPreviewCardProps {
  preview: ResolvedLogoPreview;
  companyName?: string;
  fileName?: string;
  rawUrl?: string;
  hasCustomValue?: boolean;
  onClear?: () => void;
}

export function CompanyLogoPreviewCard({
  preview,
  companyName = '',
  fileName = '',
  rawUrl = '',
  hasCustomValue = false,
  onClear,
}: CompanyLogoPreviewCardProps) {
  const [loadState, setLoadState] = useState<'idle' | 'loading' | 'loaded' | 'error'>(
    preview.src ? 'loading' : 'idle',
  );

  useEffect(() => {
    if (preview.src) {
      setLoadState('loading');
    } else {
      setLoadState('idle');
    }
  }, [preview.src]);

  const initials =
    companyName
      .trim()
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((w) => w[0].toUpperCase())
      .join('') || 'LOGO';

  let badgeText = 'OPTIONAL';
  let badgeClass = 'bg-slate-200 text-slate-700';
  let statusMessage =
    'Upload a PNG, JPG, or WebP file or paste a public HTTPS logo URL to preview it here.';

  if (preview.invalidUrl) {
    badgeText = 'INVALID URL';
    badgeClass = 'bg-rose-100 text-rose-700 border border-rose-200';
    statusMessage = 'Enter a valid public https:// image URL (private or local addresses are blocked).';
  } else if (preview.src && loadState === 'error') {
    badgeText = 'LOAD ERROR';
    badgeClass = 'bg-rose-100 text-rose-700 border border-rose-200';
    statusMessage = 'Unable to load image preview. Verify the URL is reachable or upload an image file.';
  } else if (preview.sourceKind === 'uploaded') {
    badgeText = 'UPLOADED';
    badgeClass = 'bg-emerald-100 text-emerald-700 border border-emerald-200';
    statusMessage = fileName ? `Uploaded file: ${fileName}` : 'Uploaded image ready for preview.';
  } else if (preview.sourceKind === 'url') {
    badgeText = loadState === 'loaded' ? 'HTTPS URL' : 'LOADING...';
    badgeClass =
      loadState === 'loaded'
        ? 'bg-emerald-100 text-emerald-700 border border-emerald-200'
        : 'bg-blue-100 text-blue-700 border border-blue-200';
    statusMessage = rawUrl.trim() || preview.src || 'Public HTTPS logo URL ready.';
  } else if (preview.sourceKind === 'stored') {
    badgeText = 'CURRENT LOGO';
    badgeClass = 'bg-blue-100 text-blue-700 border border-blue-200';
    statusMessage = 'Currently saved organization logo.';
  }

  return (
    <div
      data-testid="company-logo-preview-card"
      className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-slate-200 bg-slate-50 p-3.5"
    >
      <div className="flex items-center gap-3.5 min-w-0 flex-1">
        <div
          data-testid="company-logo-thumbnail"
          className={`relative h-16 w-16 rounded-2xl border flex items-center justify-center overflow-hidden flex-shrink-0 ${
            preview.invalidUrl || loadState === 'error'
              ? 'border-rose-300 bg-rose-50 text-rose-600'
              : preview.src
                ? 'border-slate-200 bg-white'
                : 'border-slate-300 bg-slate-900 text-blue-300'
          }`}
        >
          {preview.src && loadState !== 'error' ? (
            <>
              <img
                src={preview.src}
                alt="Company logo thumbnail preview"
                onLoad={() => setLoadState('loaded')}
                onError={() => setLoadState('error')}
                className="h-full w-full object-cover"
              />
              {loadState === 'loading' && (
                <div className="absolute inset-0 bg-white/75 flex items-center justify-center">
                  <span className="h-4 w-4 rounded-full border-2 border-blue-600 border-t-transparent animate-spin" />
                </div>
              )}
            </>
          ) : preview.invalidUrl || loadState === 'error' ? (
            <span className="text-xs font-bold">!</span>
          ) : (
            <span className="text-xs font-bold tracking-wider">{initials}</span>
          )}
        </div>

        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <p className="text-xs font-semibold text-slate-800">Logo Thumbnail Preview</p>
            <span
              className={`inline-flex items-center rounded-full px-2 py-0.5 text-[10px] font-bold tracking-wide ${badgeClass}`}
            >
              {badgeText}
            </span>
          </div>
          <p
            className={`text-xs truncate ${
              preview.invalidUrl || loadState === 'error' ? 'text-rose-600' : 'text-slate-500'
            }`}
            title={statusMessage}
          >
            {statusMessage}
          </p>
        </div>
      </div>

      {hasCustomValue && onClear && (
        <button
          type="button"
          onClick={onClear}
          className="rounded-lg border border-slate-300 bg-white hover:bg-slate-100 px-3 py-1.5 text-xs font-semibold text-slate-700 whitespace-nowrap"
        >
          Clear Logo
        </button>
      )}
    </div>
  );
}

export interface OrgWizardPayload {
  name: string;
  code?: string;
  logoBase64?: string;
  logoUrl?: string;
  address?: string;
  contactPhone?: string;
  geofenceRequired: boolean;
  defaultShifts: OrgWizardShift[];
  departments: OrgWizardDepartment[];
}

interface AdminOrgSetupWizardProps {
  apiBaseUrl: string;
  submitting: boolean;
  onCancel: () => void;
  onComplete: (payload: OrgWizardPayload) => Promise<void>;
}

const STEP_LABELS = ['Identity & Logo', 'Default Shifts', 'Departments', 'Review & Launch'];

export function AdminOrgSetupWizard({
  apiBaseUrl,
  submitting,
  onCancel,
  onComplete,
}: AdminOrgSetupWizardProps) {
  const [step, setStep] = useState(0);
  const [stepError, setStepError] = useState('');

  // Step 1: Identity
  const [name, setName] = useState('');
  const [code, setCode] = useState('');
  const [logoUrl, setLogoUrl] = useState('');
  const [logoBase64, setLogoBase64] = useState('');
  const [logoFileName, setLogoFileName] = useState('');
  const [address, setAddress] = useState('');
  const [contactPhone, setContactPhone] = useState('');
  const [geofenceRequired, setGeofenceRequired] = useState(true);
  const [reviewLogoError, setReviewLogoError] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  // Step 2: Default Shifts
  const [shifts, setShifts] = useState<OrgWizardShift[]>(SHIFT_PRESETS.slice(0, 3));
  const [customShiftCode, setCustomShiftCode] = useState('');
  const [customShiftName, setCustomShiftName] = useState('');
  const [customShiftStart, setCustomShiftStart] = useState('08:00');
  const [customShiftEnd, setCustomShiftEnd] = useState('17:00');

  // Step 3: Initial Department Structure
  const [departments, setDepartments] = useState<OrgWizardDepartment[]>(DEPARTMENT_PRESETS.slice(0, 3));
  const [customDeptName, setCustomDeptName] = useState('');
  const [customDeptGroup, setCustomDeptGroup] = useState('');
  const [customDeptShift, setCustomDeptShift] = useState('A');

  function handleLogoFileChange(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
      setStepError('Logo must be a JPEG, PNG, or WebP image.');
      return;
    }
    if (file.size > 5 * 1024 * 1024) {
      setStepError('Logo file must be under 5 MB.');
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        setLogoBase64(reader.result);
        setLogoFileName(file.name);
        setLogoUrl('');
        setReviewLogoError(false);
        setStepError('');
      }
    };
    reader.readAsDataURL(file);
  }

  function clearWizardLogo() {
    setLogoBase64('');
    setLogoFileName('');
    setLogoUrl('');
    setReviewLogoError(false);
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
    }
  }

  function toggleShiftPreset(preset: OrgWizardShift) {
    setStepError('');
    setShifts((prev) =>
      prev.some((s) => s.code.toUpperCase() === preset.code.toUpperCase())
        ? prev.filter((s) => s.code.toUpperCase() !== preset.code.toUpperCase())
        : [...prev, preset],
    );
  }

  function addCustomShift() {
    const cleanCode = customShiftCode.trim().toUpperCase().replace(/[^A-Z0-9_-]/g, '').slice(0, 12);
    const cleanName = customShiftName.trim().slice(0, 60);
    if (!cleanCode || cleanName.length < 2) {
      setStepError('Enter a shift code and shift name.');
      return;
    }
    if (!TIME_24H_REGEX.test(customShiftStart.trim()) || !TIME_24H_REGEX.test(customShiftEnd.trim())) {
      setStepError('Shift times must use 24-hour HH:mm format (e.g. 08:00).');
      return;
    }
    if (shifts.some((s) => s.code.toUpperCase() === cleanCode)) {
      setStepError(`Shift code "${cleanCode}" is already configured.`);
      return;
    }
    if (shifts.length >= 20) {
      setStepError('Maximum 20 default shifts allowed.');
      return;
    }
    setShifts((prev) => [
      ...prev,
      {
        code: cleanCode,
        displayName: cleanName,
        startTime: customShiftStart.trim(),
        endTime: customShiftEnd.trim(),
      },
    ]);
    setCustomShiftCode('');
    setCustomShiftName('');
    setStepError('');
  }

  function toggleDeptPreset(preset: OrgWizardDepartment) {
    setStepError('');
    setDepartments((prev) => {
      if (prev.some((d) => d.name.toLowerCase() === preset.name.toLowerCase())) {
        return prev.filter((d) => d.name.toLowerCase() !== preset.name.toLowerCase());
      }
      const shiftExists = shifts.some((s) => s.code === preset.defaultShiftCode);
      const fallbackShift = shifts[0]?.code || '';
      return [
        ...prev,
        {
          ...preset,
          defaultShiftCode: shiftExists ? preset.defaultShiftCode : fallbackShift,
        },
      ];
    });
  }

  function addCustomDepartment() {
    const cleanName = customDeptName.trim().slice(0, 80);
    if (cleanName.length < 2) {
      setStepError('Enter a department name (at least 2 characters).');
      return;
    }
    if (departments.some((d) => d.name.toLowerCase() === cleanName.toLowerCase())) {
      setStepError(`Department "${cleanName}" is already added.`);
      return;
    }
    if (departments.length >= 40) {
      setStepError('Maximum 40 initial departments allowed.');
      return;
    }
    const validShift =
      shifts.find((s) => s.code === customDeptShift)?.code || shifts[0]?.code || '';
    setDepartments((prev) => [
      ...prev,
      {
        name: cleanName,
        parentGroup: customDeptGroup.trim().slice(0, 80),
        description: '',
        defaultShiftCode: validShift,
      },
    ]);
    setCustomDeptName('');
    setCustomDeptGroup('');
    setStepError('');
  }

  function handleNext() {
    setStepError('');
    if (step === 0) {
      const cleanName = name.trim();
      const cleanCode = code.trim().toUpperCase().replace(/[^A-Z0-9_-]/g, '');
      if (cleanName.length < 2) {
        setStepError('Enter an official company name (at least 2 characters).');
        return;
      }
      if (cleanCode.length > 0 && cleanCode.length < 3) {
        setStepError('Company code must be at least 3 characters.');
        return;
      }
      if (!logoBase64 && logoUrl.trim()) {
        const checked = resolveSafePublicLogoSrc(logoUrl, apiBaseUrl);
        if (checked.invalidUrl) {
          setStepError('Logo URL must be a valid public https:// image URL.');
          return;
        }
      }
      if (!cleanCode) {
        setCode(generateCompanyCode(cleanName));
      }
    } else if (step === 1 && shifts.length === 0) {
      setStepError('Configure at least 1 default shift before continuing.');
      return;
    } else if (step === 2 && departments.length === 0) {
      setStepError('Configure at least 1 initial department before continuing.');
      return;
    }
    setStep((prev) => Math.min(3, prev + 1));
  }

  async function handleLaunch() {
    setStepError('');
    const cleanName = name.trim();
    const cleanCode = code.trim().toUpperCase().replace(/[^A-Z0-9_-]/g, '');
    await onComplete({
      name: cleanName,
      code: cleanCode || generateCompanyCode(cleanName),
      logoBase64: logoBase64 || undefined,
      logoUrl: !logoBase64 && logoUrl.trim() ? logoUrl.trim() : undefined,
      address: address.trim() || undefined,
      contactPhone: contactPhone.trim() || undefined,
      geofenceRequired,
      defaultShifts: shifts,
      departments,
    });
  }

  const draftPreview = resolveSafePublicLogoSrc(logoBase64 || logoUrl, apiBaseUrl);

  return (
    <div className="rounded-2xl bg-white border border-blue-200 shadow-sm overflow-hidden">
      {/* Dark Stepper Header */}
      <div className="bg-slate-950 text-slate-100 p-5 space-y-4">
        <div className="flex items-center justify-between gap-4">
          <div>
            <p className="text-xs font-mono uppercase tracking-widest text-blue-400">
              ORGANIZATION SETUP WIZARD
            </p>
            <h3 className="text-lg font-bold mt-0.5">
              Step {step + 1} of 4 • {STEP_LABELS[step]}
            </h3>
          </div>
          <button
            type="button"
            onClick={onCancel}
            className="rounded-lg border border-slate-700 px-3 py-1.5 text-xs font-medium text-slate-300 hover:bg-slate-800"
          >
            Cancel
          </button>
        </div>

        <div className="h-1.5 w-full rounded-full bg-slate-800 overflow-hidden">
          <div
            className="h-full bg-emerald-500 transition-all duration-300"
            style={{ width: `${((step + 1) / 4) * 100}%` }}
          />
        </div>

        <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
          {STEP_LABELS.map((label, idx) => {
            const done = idx < step;
            const current = idx === step;
            return (
              <button
                key={label}
                type="button"
                disabled={!done}
                onClick={() => {
                  if (done) {
                    setStepError('');
                    setStep(idx);
                  }
                }}
                className={`flex items-center gap-2 rounded-xl px-2.5 py-2 text-left text-xs transition ${
                  current
                    ? 'bg-blue-600/25 border border-blue-400/50 text-white font-semibold'
                    : done
                      ? 'bg-emerald-500/15 border border-emerald-500/30 text-emerald-200 hover:bg-emerald-500/25 cursor-pointer'
                      : 'bg-slate-900 border border-slate-800 text-slate-500 cursor-default'
                }`}
              >
                <span
                  className={`h-5 w-5 rounded-full flex items-center justify-center text-[11px] font-bold flex-shrink-0 ${
                    done
                      ? 'bg-emerald-500 text-white'
                      : current
                        ? 'bg-blue-500 text-white'
                        : 'bg-slate-800 text-slate-400'
                  }`}
                >
                  {done ? '✓' : idx + 1}
                </span>
                <span className="truncate">{label}</span>
              </button>
            );
          })}
        </div>
      </div>

      {/* Step Content */}
      <div className="p-6 space-y-5">
        {stepError && (
          <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
            {stepError}
          </div>
        )}

        {step === 0 && (
          <div className="space-y-4">
            <p className="text-sm text-slate-500">
              Set the organization&apos;s official identity, unique verification code, logo, and attendance perimeter policy.
            </p>
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <label className="block space-y-1">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Official Company Name *
                </span>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => {
                    setName(e.target.value);
                    setStepError('');
                  }}
                  placeholder="e.g. Apex Facility Services"
                  className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                />
              </label>

              <label className="block space-y-1">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Unique Company Code *
                </span>
                <div className="flex gap-2">
                  <input
                    type="text"
                    value={code}
                    onChange={(e) =>
                      setCode(e.target.value.toUpperCase().replace(/[^A-Z0-9_-]/g, ''))
                    }
                    placeholder="Auto-generated if blank"
                    className="flex-1 rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm font-mono uppercase"
                  />
                  <button
                    type="button"
                    onClick={() => setCode(generateCompanyCode(name))}
                    className="rounded-xl border border-slate-300 bg-slate-50 hover:bg-slate-100 px-3 py-2 text-xs font-semibold text-slate-700 whitespace-nowrap"
                  >
                    Auto Code
                  </button>
                </div>
              </label>

              <label className="block space-y-1">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Company Logo (Upload PNG/JPG/WebP)
                </span>
                <input
                  ref={fileInputRef}
                  type="file"
                  accept="image/png,image/jpeg,image/webp"
                  onChange={handleLogoFileChange}
                  className="w-full rounded-xl border border-slate-300 px-3 py-2 text-xs text-slate-700"
                />
              </label>

              <label className="block space-y-1">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Or Logo HTTPS URL
                </span>
                <input
                  type="url"
                  value={logoUrl}
                  onChange={(e) => {
                    const next = e.target.value;
                    setLogoUrl(next);
                    setReviewLogoError(false);
                    setStepError('');
                    if (next.trim()) {
                      setLogoBase64('');
                      setLogoFileName('');
                      if (fileInputRef.current) {
                        fileInputRef.current.value = '';
                      }
                    }
                  }}
                  placeholder="https://example.com/logo.png"
                  className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                />
              </label>
            </div>

            <CompanyLogoPreviewCard
              preview={draftPreview}
              companyName={name}
              fileName={logoFileName}
              rawUrl={logoUrl}
              hasCustomValue={Boolean(logoBase64 || logoUrl.trim())}
              onClear={clearWizardLogo}
            />

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <label className="block space-y-1">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Primary Campus / Address
                </span>
                <input
                  type="text"
                  value={address}
                  onChange={(e) => setAddress(e.target.value)}
                  placeholder="Headquarters or primary site"
                  className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                />
              </label>

              <label className="block space-y-1">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-600">
                  Contact Phone
                </span>
                <input
                  type="tel"
                  value={contactPhone}
                  onChange={(e) => setContactPhone(e.target.value)}
                  placeholder="+91 9876543210"
                  className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm"
                />
              </label>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-4 rounded-xl bg-slate-50 border border-slate-200 p-3.5">
              <div>
                <p className="text-xs font-semibold text-slate-800">Require Site Geofence</p>
                <p className="text-xs text-slate-500">
                  Enforce office perimeter verification during shift clock-ins.
                </p>
              </div>
              <input
                type="checkbox"
                checked={geofenceRequired}
                onChange={(e) => setGeofenceRequired(e.target.checked)}
                aria-label="Require site geofence"
                className="h-4 w-4 accent-blue-600"
              />
            </div>
          </div>
        )}

        {step === 1 && (
          <div className="space-y-4">
            <p className="text-sm text-slate-500">
              Select starter shift templates or add custom 24-hour shift windows for this organization.
            </p>

            <div className="flex flex-wrap gap-2">
              {SHIFT_PRESETS.map((preset) => {
                const active = shifts.some((s) => s.code === preset.code);
                return (
                  <button
                    key={preset.code}
                    type="button"
                    onClick={() => toggleShiftPreset(preset)}
                    className={`rounded-full px-3.5 py-1.5 text-xs font-semibold border transition ${
                      active
                        ? 'bg-blue-600 text-white border-blue-600'
                        : 'bg-white text-slate-700 border-slate-300 hover:bg-slate-50'
                    }`}
                  >
                    {active ? '✓ ' : '+ '}
                    {preset.code} • {preset.displayName} ({preset.startTime}–{preset.endTime})
                  </button>
                );
              })}
            </div>

            <div className="space-y-2">
              {shifts.map((sh) => (
                <div
                  key={sh.code}
                  className="flex items-center justify-between rounded-xl border border-slate-200 bg-slate-50 px-4 py-2.5"
                >
                  <div className="flex items-center gap-3">
                    <span className="rounded-lg bg-blue-100 text-blue-800 font-mono text-xs font-bold px-2.5 py-1">
                      {sh.code}
                    </span>
                    <div>
                      <p className="text-sm font-semibold text-slate-900">{sh.displayName}</p>
                      <p className="text-xs font-mono text-slate-500">
                        {sh.startTime} – {sh.endTime}
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => setShifts((prev) => prev.filter((item) => item.code !== sh.code))}
                    className="text-xs font-semibold text-rose-600 hover:text-rose-700 px-2 py-1"
                  >
                    Remove
                  </button>
                </div>
              ))}
            </div>

            <div className="rounded-xl border border-slate-200 p-4 space-y-3">
              <p className="text-xs font-semibold uppercase tracking-wide text-blue-700">
                Add Custom Shift
              </p>
              <div className="grid grid-cols-1 sm:grid-cols-5 gap-2">
                <input
                  type="text"
                  value={customShiftCode}
                  onChange={(e) =>
                    setCustomShiftCode(e.target.value.toUpperCase().replace(/[^A-Z0-9_-]/g, '').slice(0, 8))
                  }
                  placeholder="Code (D1)"
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm font-mono uppercase"
                />
                <input
                  type="text"
                  value={customShiftName}
                  onChange={(e) => setCustomShiftName(e.target.value)}
                  placeholder="Shift Name"
                  className="sm:col-span-2 rounded-xl border border-slate-300 px-3 py-2 text-sm"
                />
                <div className="flex gap-1.5">
                  <input
                    type="text"
                    value={customShiftStart}
                    onChange={(e) => setCustomShiftStart(e.target.value.slice(0, 5))}
                    placeholder="08:00"
                    className="w-full rounded-xl border border-slate-300 px-2.5 py-2 text-xs font-mono"
                  />
                  <input
                    type="text"
                    value={customShiftEnd}
                    onChange={(e) => setCustomShiftEnd(e.target.value.slice(0, 5))}
                    placeholder="17:00"
                    className="w-full rounded-xl border border-slate-300 px-2.5 py-2 text-xs font-mono"
                  />
                </div>
                <button
                  type="button"
                  onClick={addCustomShift}
                  className="rounded-xl bg-slate-900 hover:bg-slate-800 text-white text-xs font-semibold px-3 py-2"
                >
                  + Add Shift
                </button>
              </div>
            </div>
          </div>
        )}

        {step === 2 && (
          <div className="space-y-4">
            <p className="text-sm text-slate-500">
              Define the initial department hierarchy and assign each department its default shift.
            </p>

            <div className="flex flex-wrap gap-2">
              {DEPARTMENT_PRESETS.map((preset) => {
                const active = departments.some(
                  (d) => d.name.toLowerCase() === preset.name.toLowerCase(),
                );
                return (
                  <button
                    key={preset.name}
                    type="button"
                    onClick={() => toggleDeptPreset(preset)}
                    className={`rounded-full px-3.5 py-1.5 text-xs font-semibold border transition ${
                      active
                        ? 'bg-emerald-600 text-white border-emerald-600'
                        : 'bg-white text-slate-700 border-slate-300 hover:bg-slate-50'
                    }`}
                  >
                    {active ? '✓ ' : '+ '}
                    {preset.name}
                  </button>
                );
              })}
            </div>

            <div className="space-y-2">
              {departments.map((dep) => (
                <div
                  key={dep.name}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-slate-200 bg-slate-50 px-4 py-2.5"
                >
                  <div>
                    <p className="text-sm font-semibold text-slate-900">{dep.name}</p>
                    {dep.parentGroup && (
                      <p className="text-xs text-slate-500">Division: {dep.parentGroup}</p>
                    )}
                  </div>
                  <div className="flex items-center gap-2">
                    {shifts.length > 0 && (
                      <select
                        value={dep.defaultShiftCode}
                        aria-label={`Default shift for ${dep.name}`}
                        onChange={(e) =>
                          setDepartments((prev) =>
                            prev.map((item) =>
                              item.name === dep.name
                                ? { ...item, defaultShiftCode: e.target.value }
                                : item,
                            ),
                          )
                        }
                        className="rounded-lg border border-slate-300 bg-white px-2.5 py-1 text-xs font-mono"
                      >
                        {shifts.map((s) => (
                          <option key={s.code} value={s.code}>
                            Shift {s.code} ({s.startTime}–{s.endTime})
                          </option>
                        ))}
                      </select>
                    )}
                    <button
                      type="button"
                      onClick={() =>
                        setDepartments((prev) => prev.filter((item) => item.name !== dep.name))
                      }
                      className="text-xs font-semibold text-rose-600 hover:text-rose-700 px-2 py-1"
                    >
                      Remove
                    </button>
                  </div>
                </div>
              ))}
            </div>

            <div className="rounded-xl border border-slate-200 p-4 space-y-3">
              <p className="text-xs font-semibold uppercase tracking-wide text-emerald-700">
                Add Custom Department
              </p>
              <div className="grid grid-cols-1 sm:grid-cols-4 gap-2">
                <input
                  type="text"
                  value={customDeptName}
                  onChange={(e) => setCustomDeptName(e.target.value)}
                  placeholder="Department Name"
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                />
                <input
                  type="text"
                  value={customDeptGroup}
                  onChange={(e) => setCustomDeptGroup(e.target.value)}
                  placeholder="Division / Unit (Optional)"
                  className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
                />
                <select
                  value={customDeptShift}
                  onChange={(e) => setCustomDeptShift(e.target.value)}
                  aria-label="Custom department default shift"
                  className="rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs font-mono"
                >
                  {shifts.map((s) => (
                    <option key={s.code} value={s.code}>
                      Shift {s.code}
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  onClick={addCustomDepartment}
                  className="rounded-xl bg-slate-900 hover:bg-slate-800 text-white text-xs font-semibold px-3 py-2"
                >
                  + Add Department
                </button>
              </div>
            </div>
          </div>
        )}

        {step === 3 && (
          <div className="space-y-4">
            <p className="text-sm text-slate-500">
              Confirm the organization profile, default shifts, and initial departments before provisioning.
            </p>
            <div className="rounded-xl border border-emerald-200 bg-emerald-50/60 p-4 flex items-center gap-4">
              {draftPreview.src && !reviewLogoError ? (
                <img
                  src={draftPreview.src}
                  alt="Company logo preview"
                  onError={() => setReviewLogoError(true)}
                  className="h-14 w-14 rounded-2xl object-cover border border-emerald-200 bg-white flex-shrink-0"
                />
              ) : (
                <div className="h-14 w-14 rounded-2xl bg-slate-900 text-blue-300 font-bold text-sm flex items-center justify-center flex-shrink-0">
                  {name.trim().slice(0, 2).toUpperCase() || 'CO'}
                </div>
              )}
              <div>
                <p className="text-base font-bold text-slate-900">{name.trim()}</p>
                <p className="text-xs font-mono font-semibold text-blue-700">
                  CODE: {code.trim() || 'AUTO'}
                </p>
                <p className="text-xs text-slate-600">
                  {[address.trim(), contactPhone.trim(), geofenceRequired ? 'Geofence On' : 'Geofence Optional']
                    .filter(Boolean)
                    .join(' • ')}
                </p>
              </div>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div className="rounded-xl border border-slate-200 p-4 space-y-2">
                <p className="text-xs font-semibold uppercase tracking-wide text-blue-700">
                  Default Shifts ({shifts.length})
                </p>
                <ul className="space-y-1 text-sm text-slate-700">
                  {shifts.map((s) => (
                    <li key={s.code}>
                      <span className="font-mono font-semibold text-blue-700">{s.code}</span> —{' '}
                      {s.displayName} ({s.startTime}–{s.endTime})
                    </li>
                  ))}
                </ul>
              </div>
              <div className="rounded-xl border border-slate-200 p-4 space-y-2">
                <p className="text-xs font-semibold uppercase tracking-wide text-emerald-700">
                  Initial Departments ({departments.length})
                </p>
                <ul className="space-y-1 text-sm text-slate-700">
                  {departments.map((d) => (
                    <li key={d.name}>
                      <span className="font-semibold">{d.name}</span>
                      {d.parentGroup ? ` • ${d.parentGroup}` : ''}
                      {d.defaultShiftCode ? ` (Shift ${d.defaultShiftCode})` : ''}
                    </li>
                  ))}
                </ul>
              </div>
            </div>
          </div>
        )}

        {/* Footer Controls */}
        <div className="flex items-center justify-between pt-3 border-t border-slate-200">
          {step > 0 ? (
            <button
              type="button"
              disabled={submitting}
              onClick={() => {
                setStepError('');
                setStep((s) => Math.max(0, s - 1));
              }}
              className="rounded-xl border border-slate-300 bg-white hover:bg-slate-50 px-4 py-2.5 text-sm font-semibold text-slate-700"
            >
              ← Back
            </button>
          ) : (
            <span className="text-xs text-slate-400">Step 1 of 4</span>
          )}

          {step < 3 ? (
            <button
              type="button"
              disabled={submitting}
              onClick={handleNext}
              className="rounded-xl bg-blue-600 hover:bg-blue-500 px-5 py-2.5 text-sm font-semibold text-white transition"
            >
              Next: {STEP_LABELS[step + 1]} →
            </button>
          ) : (
            <button
              type="button"
              disabled={submitting}
              onClick={handleLaunch}
              className="rounded-xl bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 px-5 py-2.5 text-sm font-semibold text-white transition"
            >
              {submitting ? 'Provisioning Organization...' : 'Launch Organization'}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
