'use client';

import React, { useState } from 'react';

export interface ImportHistoryRecord {
  id: string;
  file_name: string;
  imported_by_code: string;
  total_rows: number;
  created_count: number;
  updated_count: number;
  deactivated_count: number;
  error_count: number;
  error_report_json: string[];
  imported_at: string;
}

export interface MasterStaffPreview {
  fileName: string;
  totalRows: number;
  createCount: number;
  updateCount: number;
  deactivateCount: number;
  preservedMissingStaffCount: number;
  validItems: Array<{
    rowNumber: number;
    action: 'CREATE' | 'UPDATE' | 'DEACTIVATE';
    row: {
      employeeCode: string;
      employeeName: string;
      mobileNumber: string;
      designation: string;
      department: string;
      companySite: string;
      building: string;
      floor: string;
      assignedSupervisor: string;
      employmentStatus: string;
    };
  }>;
  errors: string[];
}

export interface DailyRosterRecord {
  id: string;
  roster_date: string;
  employee_code: string;
  employee_name: string;
  contact_number?: string;
  designation?: string;
  building_name: string;
  floor_name: string;
  work_area: string;
  shift_name: string;
  start_time: string;
  end_time: string;
  notes: string;
  updated_by_code: string;
  updated_by_role: string;
}

export interface FeedbackRecord {
  id: string;
  ticket_code: string;
  submitted_by_code: string;
  submitted_by_name: string;
  submitted_by_role: string;
  category: string;
  priority: string;
  title: string;
  description: string;
  status: string;
  backend_team_response: string;
  updated_by_code?: string;
  created_at: string;
}

function triggerFileDownload(filename: string, content: string, mime = 'text/csv;charset=utf-8;') {
  const blob = new Blob([content], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

export function AdminMasterStaffPanel({
  importHistory,
  onDownloadTemplate,
  onExportExisting,
  onPreviewImport,
  onConfirmImport,
}: {
  importHistory: ImportHistoryRecord[];
  onDownloadTemplate: () => Promise<{ fileName: string; csvContent: string }>;
  onExportExisting: () => Promise<{ fileName: string; csvContent: string }>;
  onPreviewImport: (fileName: string, csvContent: string) => Promise<MasterStaffPreview>;
  onConfirmImport: (fileName: string, csvContent: string) => Promise<void>;
}) {
  const [uploadName, setUploadName] = useState('');
  const [uploadCsv, setUploadCsv] = useState('');
  const [preview, setPreview] = useState<MasterStaffPreview | null>(null);
  const [busy, setBusy] = useState(false);

  async function handleFileSelected(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    setBusy(true);
    try {
      const text = await file.text();
      setUploadName(file.name);
      setUploadCsv(text);
      const res = await onPreviewImport(file.name, text);
      setPreview(res);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-2xl font-bold text-slate-900">Master Staff Sheet (Excel Import & Export)</h2>
        <p className="text-sm text-slate-600 mt-1">
          Centralized staff & supervisor master sheet. Existing IDs update, new IDs create, Inactive deactivates, and unlisted staff are never deleted.
        </p>
      </div>

      <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
        <div className="flex flex-wrap gap-3">
          <button
            type="button"
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              try {
                const res = await onDownloadTemplate();
                triggerFileDownload(res.fileName, res.csvContent);
              } finally {
                setBusy(false);
              }
            }}
            className="rounded-xl border border-slate-300 bg-slate-50 hover:bg-slate-100 px-4 py-2.5 text-sm font-semibold text-slate-800"
          >
            Download Excel Template
          </button>

          <button
            type="button"
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              try {
                const res = await onExportExisting();
                triggerFileDownload(res.fileName, res.csvContent);
              } finally {
                setBusy(false);
              }
            }}
            className="rounded-xl bg-blue-600 hover:bg-blue-500 text-white px-4 py-2.5 text-sm font-semibold"
          >
            Export Existing Staff Details
          </button>

          <label className="rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white px-4 py-2.5 text-sm font-semibold cursor-pointer inline-flex items-center">
            Import Updated Sheet (Preview First)
            <input
              type="file"
              accept=".csv,text/csv"
              onChange={handleFileSelected}
              className="hidden"
            />
          </label>
        </div>

        <p className="text-xs text-slate-500">
          Required columns: Employee ID, Employee Name, Mobile Number, Designation, Department, Company/Site, Building, Floor, Assigned Supervisor, Employment Status.
        </p>

        {preview && (
          <div className="rounded-2xl border-2 border-blue-200 bg-blue-50/40 p-4 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="font-bold text-slate-900">Import Preview: {preview.fileName}</h3>
              <div className="flex flex-wrap gap-2 text-xs font-semibold">
                <span className="px-2.5 py-1 rounded-full bg-emerald-100 text-emerald-800">+{preview.createCount} Create</span>
                <span className="px-2.5 py-1 rounded-full bg-blue-100 text-blue-800">{preview.updateCount} Update</span>
                <span className="px-2.5 py-1 rounded-full bg-amber-100 text-amber-800">{preview.deactivateCount} Deactivate</span>
                <span className="px-2.5 py-1 rounded-full bg-slate-200 text-slate-700">{preview.preservedMissingStaffCount} Unlisted Preserved</span>
              </div>
            </div>

            {preview.errors.length > 0 && (
              <div className="rounded-xl bg-rose-50 border border-rose-200 p-3 text-xs text-rose-800 space-y-1">
                <p className="font-semibold">Validation Issues ({preview.errors.length} skipped):</p>
                {preview.errors.map((err, i) => (
                  <p key={i}>• {err}</p>
                ))}
              </div>
            )}

            <div className="overflow-x-auto max-h-64">
              <table className="w-full text-xs text-left">
                <thead className="border-b text-slate-500">
                  <tr>
                    <th className="py-1.5 pr-3">Action</th>
                    <th className="py-1.5 pr-3">Emp ID</th>
                    <th className="py-1.5 pr-3">Name</th>
                    <th className="py-1.5 pr-3">Mobile</th>
                    <th className="py-1.5 pr-3">Building / Floor</th>
                    <th className="py-1.5">Supervisor</th>
                  </tr>
                </thead>
                <tbody>
                  {preview.validItems.map((item) => (
                    <tr key={item.rowNumber} className="border-b last:border-0">
                      <td className="py-1.5 pr-3 font-semibold">{item.action}</td>
                      <td className="py-1.5 pr-3 font-mono">{item.row.employeeCode}</td>
                      <td className="py-1.5 pr-3">{item.row.employeeName}</td>
                      <td className="py-1.5 pr-3 font-mono">{item.row.mobileNumber}</td>
                      <td className="py-1.5 pr-3">{item.row.building} • {item.row.floor}</td>
                      <td className="py-1.5">{item.row.assignedSupervisor}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="flex gap-2 justify-end">
              <button
                type="button"
                onClick={() => setPreview(null)}
                className="rounded-xl border border-slate-300 px-4 py-2 text-xs font-semibold"
              >
                Cancel
              </button>
              <button
                type="button"
                disabled={busy || preview.validItems.length === 0}
                onClick={async () => {
                  setBusy(true);
                  try {
                    await onConfirmImport(uploadName, uploadCsv);
                    setPreview(null);
                  } finally {
                    setBusy(false);
                  }
                }}
                className="rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white px-4 py-2 text-xs font-semibold"
              >
                Confirm & Sync Import
              </button>
            </div>
          </div>
        )}
      </section>

      <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
        <h3 className="font-bold text-slate-900">Import History & Error Reports</h3>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="text-xs font-mono text-slate-500 border-b">
              <tr>
                <th className="py-2 pr-3">File</th>
                <th className="py-2 pr-3">Admin</th>
                <th className="py-2 pr-3">Created</th>
                <th className="py-2 pr-3">Updated</th>
                <th className="py-2 pr-3">Deactivated</th>
                <th className="py-2 pr-3">Errors</th>
                <th className="py-2">Imported At</th>
              </tr>
            </thead>
            <tbody>
              {importHistory.map((h) => (
                <tr key={h.id} className="border-b last:border-0">
                  <td className="py-2 pr-3 font-medium">{h.file_name}</td>
                  <td className="py-2 pr-3 font-mono">{h.imported_by_code}</td>
                  <td className="py-2 pr-3 text-emerald-700 font-semibold">{h.created_count}</td>
                  <td className="py-2 pr-3 text-blue-700 font-semibold">{h.updated_count}</td>
                  <td className="py-2 pr-3 text-amber-700 font-semibold">{h.deactivated_count}</td>
                  <td className="py-2 pr-3 text-rose-700 font-semibold">{h.error_count}</td>
                  <td className="py-2 text-xs text-slate-500">{new Date(h.imported_at).toLocaleString()}</td>
                </tr>
              ))}
              {importHistory.length === 0 && (
                <tr>
                  <td colSpan={7} className="py-6 text-center text-slate-500">
                    No Master Staff imports recorded yet.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}

export function AdminShiftRosterMonitorPanel({
  rosters,
}: {
  rosters: DailyRosterRecord[];
}) {
  const [buildingFilter, setBuildingFilter] = useState('ALL');
  const buildings = Array.from(new Set(rosters.map((r) => r.building_name))).sort();
  const filtered = rosters.filter((r) => buildingFilter === 'ALL' || r.building_name === buildingFilter);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-2xl font-bold text-slate-900">Supervisor Daily Shift Rosters</h2>
          <p className="text-sm text-slate-600">Monitor all supervisor-managed daily shifts across buildings and floors.</p>
        </div>
        <select
          className="rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm"
          value={buildingFilter}
          onChange={(e) => setBuildingFilter(e.target.value)}
        >
          <option value="ALL">All Buildings</option>
          {buildings.map((b) => (
            <option key={b} value={b}>{b}</option>
          ))}
        </select>
      </div>

      <div className="bg-white rounded-2xl border border-slate-200 p-5 overflow-x-auto">
        <table className="w-full text-sm text-left">
          <thead className="text-xs font-mono text-slate-500 border-b">
            <tr>
              <th className="py-2 pr-3">Date</th>
              <th className="py-2 pr-3">Employee</th>
              <th className="py-2 pr-3">Building & Floor</th>
              <th className="py-2 pr-3">Work Area</th>
              <th className="py-2 pr-3">Shift Timing</th>
              <th className="py-2">Updated By</th>
            </tr>
          </thead>
          <tbody>
            {filtered.map((r) => (
              <tr key={r.id} className="border-b last:border-0">
                <td className="py-2.5 pr-3 font-mono text-xs">{String(r.roster_date).slice(0, 10)}</td>
                <td className="py-2.5 pr-3 font-medium">
                  {r.employee_code} • {r.employee_name}
                </td>
                <td className="py-2.5 pr-3">{r.building_name} • {r.floor_name}</td>
                <td className="py-2.5 pr-3">{r.work_area}</td>
                <td className="py-2.5 pr-3 font-mono text-xs">
                  {r.shift_name} ({r.start_time}–{r.end_time})
                </td>
                <td className="py-2.5 text-xs text-slate-600">{r.updated_by_code} ({r.updated_by_role})</td>
              </tr>
            ))}
            {filtered.length === 0 && (
              <tr>
                <td colSpan={6} className="py-6 text-center text-slate-500">
                  No daily shift rosters found yet.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}

export function AdminFeedbackHubPanel({
  feedbackList,
  onSubmitFeedback,
  onRespondFeedback,
}: {
  feedbackList: FeedbackRecord[];
  onSubmitFeedback: (payload: { category: string; priority: string; title: string; description: string }) => Promise<void>;
  onRespondFeedback: (id: string, status: string, backendTeamResponse: string) => Promise<void>;
}) {
  const [category, setCategory] = useState('Feature Request');
  const [priority, setPriority] = useState('MEDIUM');
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [replyMap, setReplyMap] = useState<Record<string, { status: string; response: string }>>({});

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-2xl font-bold text-slate-900">Feedback & Change Requests</h2>
        <p className="text-sm text-slate-600">
          Collect and manage feedback or change requests from Staff, Supervisors, and Admins for the Backend Team.
        </p>
      </div>

      <form
        onSubmit={async (e) => {
          e.preventDefault();
          await onSubmitFeedback({ category, priority, title, description });
          setTitle('');
          setDescription('');
        }}
        className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3"
      >
        <h3 className="font-bold text-slate-900">Submit Change Request to Backend Team</h3>
        <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
          <select
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
            value={category}
            onChange={(e) => setCategory(e.target.value)}
          >
            <option>Feature Request</option>
            <option>Bug Report</option>
            <option>Data / Staff Update</option>
            <option>Workflow Improvement</option>
            <option>UI / Usability</option>
          </select>
          <select
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
            value={priority}
            onChange={(e) => setPriority(e.target.value)}
          >
            <option value="LOW">Low Priority</option>
            <option value="MEDIUM">Medium Priority</option>
            <option value="HIGH">High Priority</option>
            <option value="URGENT">Urgent Priority</option>
          </select>
          <input
            className="rounded-xl border border-slate-300 px-3 py-2 text-sm"
            placeholder="Short summary title"
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            required
          />
        </div>
        <textarea
          className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm"
          rows={3}
          placeholder="Describe the requested change or feedback in detail..."
          value={description}
          onChange={(e) => setDescription(e.target.value)}
          required
        />
        <button
          type="submit"
          className="rounded-xl bg-blue-600 hover:bg-blue-500 text-white px-5 py-2.5 text-sm font-semibold"
        >
          Submit Feedback
        </button>
      </form>

      <div className="space-y-3">
        {feedbackList.map((f) => {
          const edit = replyMap[f.id] || { status: f.status, response: f.backend_team_response || '' };
          return (
            <div key={f.id} className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <span className="font-mono text-xs text-blue-700 font-semibold mr-2">{f.ticket_code}</span>
                  <span className="font-bold text-slate-900">{f.title}</span>
                  <p className="text-xs text-slate-500 mt-0.5">
                    {f.category} • {f.priority} • Submitted by {f.submitted_by_name} ({f.submitted_by_role})
                  </p>
                </div>
                <span className="px-2.5 py-1 rounded-full text-xs font-semibold bg-slate-100 text-slate-700">
                  {f.status}
                </span>
              </div>
              <p className="text-sm text-slate-700">{f.description}</p>
              <div className="grid grid-cols-1 md:grid-cols-4 gap-2 pt-2 border-t">
                <select
                  className="rounded-xl border border-slate-300 px-3 py-2 text-xs"
                  value={edit.status}
                  onChange={(e) => setReplyMap({ ...replyMap, [f.id]: { ...edit, status: e.target.value } })}
                >
                  {['OPEN', 'IN_REVIEW', 'PLANNED', 'IN_PROGRESS', 'COMPLETED', 'DECLINED'].map((st) => (
                    <option key={st} value={st}>{st}</option>
                  ))}
                </select>
                <input
                  className="md:col-span-2 rounded-xl border border-slate-300 px-3 py-2 text-xs"
                  placeholder="Backend team response..."
                  value={edit.response}
                  onChange={(e) => setReplyMap({ ...replyMap, [f.id]: { ...edit, response: e.target.value } })}
                />
                <button
                  type="button"
                  onClick={() => onRespondFeedback(f.id, edit.status, edit.response)}
                  className="rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white px-3 py-2 text-xs font-semibold"
                >
                  Save Response
                </button>
              </div>
            </div>
          );
        })}
        {feedbackList.length === 0 && (
          <div className="bg-white rounded-2xl border border-slate-200 p-8 text-center text-sm text-slate-500">
            No feedback or change requests yet.
          </div>
        )}
      </div>
    </div>
  );
}
