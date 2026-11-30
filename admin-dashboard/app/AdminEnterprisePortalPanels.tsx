'use client';

import React, { useEffect, useState } from 'react';

interface EnterprisePanelProps {
  token: string;
  apiFetch: (path: string, token: string, init?: RequestInit) => Promise<any>;
  onBanner: (msg: string) => void;
}

export function AdminAiChatbotPanel({ token, apiFetch, onBanner }: EnterprisePanelProps) {
  const [question, setQuestion] = useState('');
  const [messages, setMessages] = useState<Array<{ id?: string; role: string; message_text: string }>>([]);
  const [loading, setLoading] = useState(false);

  const quickPrompts = [
    'How many employees are present today?',
    'Who is absent today?',
    "Show this week's attendance.",
    'Show monthly attendance reports.',
    'Show supervisor-wise staff details.',
    'Show company-wise employee details.',
    'Show building-wise and floor-wise employee details.',
    'Show shift-wise staff details.',
    'Show password reset requests.',
  ];

  useEffect(() => {
    apiFetch('/api/v1/admin/ai-chat/history', token)
      .then((res) => setMessages(res.items || []))
      .catch(() => {});
  }, [token]);

  async function ask(q: string) {
    const clean = q.trim();
    if (!clean) return;
    setLoading(true);
    setMessages((prev) => [...prev, { role: 'user', message_text: clean }]);
    setQuestion('');
    try {
      const res = await apiFetch('/api/v1/admin/ai-chat', token, {
        method: 'POST',
        body: JSON.stringify({ question: clean }),
      });
      setMessages((prev) => [...prev, { role: 'model', message_text: res.answer }]);
    } catch (err: any) {
      onBanner(err?.message || 'AI query failed');
    } finally {
      setLoading(false);
    }
  }

  return (
    <section className="space-y-4">
      <div className="rounded-2xl bg-white p-6 shadow-sm border border-slate-200">
        <h2 className="text-xl font-bold text-slate-900">Admin AI Database Assistant</h2>
        <p className="text-sm text-slate-500 mt-1">
          Admin-only live PostgreSQL query assistant. Answers strictly from database records and logs every query.
        </p>
        <div className="flex flex-wrap gap-2 mt-4">
          {quickPrompts.map((p) => (
            <button
              key={p}
              onClick={() => ask(p)}
              disabled={loading}
              className="rounded-full border border-slate-300 bg-slate-50 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-blue-50 hover:border-blue-400"
            >
              {p}
            </button>
          ))}
        </div>
        <div className="mt-4 h-80 overflow-y-auto rounded-xl border border-slate-200 bg-slate-50 p-4 space-y-3">
          {messages.length === 0 ? (
            <p className="text-sm text-slate-400">Select a report chip or ask a live workforce question below.</p>
          ) : (
            messages.map((m, i) => (
              <div key={m.id || i} className={`flex ${m.role === 'user' ? 'justify-end' : 'justify-start'}`}>
                <div
                  className={`max-w-2xl rounded-xl px-4 py-2.5 text-sm whitespace-pre-wrap ${
                    m.role === 'user'
                      ? 'bg-blue-600 text-white'
                      : 'bg-white border border-slate-200 text-slate-800'
                  }`}
                >
                  {m.message_text}
                </div>
              </div>
            ))
          )}
        </div>
        <div className="mt-3 flex gap-2">
          <input
            value={question}
            onChange={(e) => setQuestion(e.target.value)}
            placeholder="Ask about attendance, absent employees, floor staff, shift changes, or password resets..."
            className="flex-1 rounded-xl border border-slate-300 px-4 py-2.5 text-sm"
          />
          <button
            onClick={() => ask(question)}
            disabled={loading || !question.trim()}
            className="rounded-xl bg-blue-600 px-5 py-2.5 text-sm font-semibold text-white disabled:opacity-50"
          >
            {loading ? 'Querying...' : 'Ask AI'}
          </button>
        </div>
      </div>
    </section>
  );
}

export function AdminPasswordAndDataResetPanel({ token, apiFetch, onBanner }: EnterprisePanelProps) {
  const [requests, setRequests] = useState<any[]>([]);
  const [audits, setAudits] = useState<any[]>([]);
  const [preview, setPreview] = useState<any>(null);
  const [resetHistory, setResetHistory] = useState<any[]>([]);
  const [tempPwd, setTempPwd] = useState('');
  const [adminPassword, setAdminPassword] = useState('');
  const [phrase, setPhrase] = useState('');
  const [scope, setScope] = useState<'OPERATIONAL' | 'FULL_SYSTEM'>('OPERATIONAL');

  async function loadAll() {
    try {
      const [pw, prev, hist] = await Promise.all([
        apiFetch('/api/v1/admin/password-resets', token),
        apiFetch('/api/v1/admin/data-reset/preview', token),
        apiFetch('/api/v1/admin/data-reset/history', token),
      ]);
      setRequests(pw.requests || []);
      setAudits(pw.auditLogs || []);
      setPreview(prev);
      setResetHistory(hist.items || []);
    } catch (err: any) {
      onBanner(err?.message || 'Unable to load security panel');
    }
  }

  useEffect(() => {
    loadAll();
  }, [token]);

  return (
    <section className="space-y-6">
      <div className="rounded-2xl bg-white p-6 shadow-sm border border-slate-200 space-y-4">
        <h2 className="text-xl font-bold text-slate-900">Password Reset Requests & Audit History</h2>
        <p className="text-sm text-slate-500">
          Issue temporary scrypt-hashed passwords (min 8 chars). Users are forced to set a new password at next login.
        </p>
        <input
          type="password"
          value={tempPwd}
          onChange={(e) => setTempPwd(e.target.value)}
          placeholder="Temporary password to issue (min 8 chars)"
          className="w-full max-w-md rounded-xl border border-slate-300 px-4 py-2 text-sm"
        />
        <div className="space-y-2">
          {requests.length === 0 ? (
            <p className="text-sm text-slate-400">No password reset requests queued.</p>
          ) : (
            requests.map((r) => (
              <div key={r.id} className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-slate-200 p-3">
                <div>
                  <p className="font-semibold text-sm">{r.employee_name} ({r.employee_code}) • {r.role}</p>
                  <p className="text-xs text-slate-500">Status: {r.status} • Reason: {r.reason}</p>
                </div>
                {r.status === 'PENDING' && (
                  <button
                    disabled={tempPwd.length < 8}
                    onClick={async () => {
                      await apiFetch(`/api/v1/admin/password-resets/${r.employee_id}/reset`, token, {
                        method: 'POST',
                        body: JSON.stringify({ temporaryPassword: tempPwd, requestId: r.id }),
                      });
                      onBanner(`Temporary password issued for ${r.employee_code}.`);
                      setTempPwd('');
                      await loadAll();
                    }}
                    className="rounded-lg bg-blue-600 px-3 py-1.5 text-xs font-semibold text-white disabled:opacity-50"
                  >
                    Approve & Issue Temp Password
                  </button>
                )}
              </div>
            ))
          )}
        </div>
        <div className="text-xs text-slate-500">Recent Password Audits: {audits.length} logged event(s).</div>
      </div>

      <div className="rounded-2xl bg-red-50/70 p-6 shadow-sm border border-red-200 space-y-4">
        <h2 className="text-xl font-bold text-red-800">Complete Data Reset (Super Admin Only)</h2>
        <p className="text-sm text-red-700">
          Automatic backup is created before deletion. Operational Reset preserves Employee Master, accounts, registered mobile numbers, companies, buildings, floors, and shift configs.
        </p>
        {preview?.counts && (
          <div className="rounded-xl bg-white p-4 border border-red-200 text-xs grid grid-cols-2 sm:grid-cols-3 gap-2">
            <div>Attendance: <b>{preview.counts.attendanceSessions}</b></div>
            <div>Weekly Rosters: <b>{preview.counts.weeklyRosters}</b></div>
            <div>Weekly Entries: <b>{preview.counts.weeklyRosterEntries}</b></div>
            <div>Daily Rosters: <b>{preview.counts.dailyShiftRosters}</b></div>
            <div>Movement Alerts: <b>{preview.counts.movementAlerts}</b></div>
            <div>Audit Logs: <b>{preview.counts.auditLogs}</b></div>
          </div>
        )}
        <div className="flex gap-2">
          <button
            onClick={() => setScope('OPERATIONAL')}
            className={`rounded-lg px-3 py-1.5 text-xs font-semibold ${scope === 'OPERATIONAL' ? 'bg-red-700 text-white' : 'bg-white border border-red-300 text-red-800'}`}
          >
            Operational Data Reset (Safe)
          </button>
          <button
            onClick={() => setScope('FULL_SYSTEM')}
            className={`rounded-lg px-3 py-1.5 text-xs font-semibold ${scope === 'FULL_SYSTEM' ? 'bg-red-700 text-white' : 'bg-white border border-red-300 text-red-800'}`}
          >
            Full-System Reset
          </button>
        </div>
        <div className="grid sm:grid-cols-2 gap-3">
          <input
            type="password"
            value={adminPassword}
            onChange={(e) => setAdminPassword(e.target.value)}
            placeholder="Super Admin Password"
            className="rounded-xl border border-red-300 bg-white px-4 py-2 text-sm"
          />
          <input
            value={phrase}
            onChange={(e) => setPhrase(e.target.value)}
            placeholder="Type RESET ALL DATA"
            className="rounded-xl border border-red-300 bg-white px-4 py-2 text-sm"
          />
        </div>
        <button
          disabled={!adminPassword || phrase.trim() !== 'RESET ALL DATA'}
          onClick={async () => {
            const res = await apiFetch('/api/v1/admin/data-reset/execute', token, {
              method: 'POST',
              body: JSON.stringify({ adminPassword, confirmationPhrase: phrase, resetScope: scope }),
            });
            onBanner(`Reset (${res.scope}) completed. Backup saved: ${res.backupFileName}`);
            setAdminPassword('');
            setPhrase('');
            await loadAll();
          }}
          className="rounded-xl bg-red-700 px-5 py-2.5 text-sm font-semibold text-white disabled:opacity-50"
        >
          Backup & Execute {scope} Reset
        </button>
        {resetHistory.length > 0 && (
          <div className="space-y-2 pt-2">
            <h3 className="text-xs font-bold uppercase text-red-900">Reset Audit Log</h3>
            {resetHistory.map((h) => (
              <div key={h.id} className="rounded-lg bg-white p-3 border border-red-100 text-xs">
                <b>{h.reset_scope}</b> by {h.admin_code} • Backup: <span className="font-mono">{h.backup_file_path}</span>
              </div>
            ))}
          </div>
        )}
      </div>
    </section>
  );
}

export function AdminOrgShiftsAndWeeklyRosterPanel({ token, apiFetch, onBanner }: EnterprisePanelProps) {
  const [data, setData] = useState<any>({ companies: [], buildings: [], floors: [], shiftConfigs: [] });
  const [rosters, setRosters] = useState<any[]>([]);
  const [compName, setCompName] = useState('');
  const [compCode, setCompCode] = useState('');
  const [shiftCode, setShiftCode] = useState('');
  const [shiftName, setShiftName] = useState('');

  async function load() {
    try {
      const [org, wr] = await Promise.all([
        apiFetch('/api/v1/master/org-and-shifts', token),
        apiFetch('/api/v1/weekly-rosters', token),
      ]);
      setData(org);
      setRosters(wr.rosters || []);
    } catch (err: any) {
      onBanner(err?.message || 'Unable to load org & shift configuration');
    }
  }

  useEffect(() => {
    load();
  }, [token]);

  return (
    <section className="space-y-6">
      <div className="rounded-2xl bg-white p-6 shadow-sm border border-slate-200 space-y-4">
        <h2 className="text-xl font-bold text-slate-900">Dynamic Company, Building, Floor & Shift Configuration</h2>
        <div className="grid sm:grid-cols-3 gap-3">
          <input value={compCode} onChange={(e) => setCompCode(e.target.value)} placeholder="Company Code" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
          <input value={compName} onChange={(e) => setCompName(e.target.value)} placeholder="Company Name" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
          <button
            onClick={async () => {
              await apiFetch('/api/v1/admin/companies', token, {
                method: 'POST',
                body: JSON.stringify({ companyCode: compCode, name: compName }),
              });
              onBanner(`Saved company ${compName}`);
              setCompCode('');
              setCompName('');
              await load();
            }}
            className="rounded-xl bg-blue-600 px-4 py-2 text-sm font-semibold text-white"
          >
            Add Company
          </button>
        </div>
        <div className="grid sm:grid-cols-3 gap-3">
          <input value={shiftCode} onChange={(e) => setShiftCode(e.target.value)} placeholder="Shift Code (e.g. B3, G1)" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
          <input value={shiftName} onChange={(e) => setShiftName(e.target.value)} placeholder="Shift Display Name" className="rounded-xl border border-slate-300 px-3 py-2 text-sm" />
          <button
            onClick={async () => {
              await apiFetch('/api/v1/admin/shift-configs', token, {
                method: 'POST',
                body: JSON.stringify({ code: shiftCode, displayName: shiftName }),
              });
              onBanner(`Saved shift code ${shiftCode}`);
              setShiftCode('');
              setShiftName('');
              await load();
            }}
            className="rounded-xl bg-emerald-600 px-4 py-2 text-sm font-semibold text-white"
          >
            Add Shift Code
          </button>
        </div>
        <div className="grid sm:grid-cols-4 gap-3 text-sm">
          <div className="rounded-xl bg-slate-50 p-3 border">Companies: <b>{(data.companies || []).length}</b></div>
          <div className="rounded-xl bg-slate-50 p-3 border">Buildings: <b>{(data.buildings || []).length}</b></div>
          <div className="rounded-xl bg-slate-50 p-3 border">Dynamic Floors: <b>{(data.floors || []).length}</b></div>
          <div className="rounded-xl bg-slate-50 p-3 border">Shift Codes: <b>{(data.shiftConfigs || []).length}</b></div>
        </div>
        <div className="pt-2">
          <h3 className="text-sm font-bold text-slate-800">Weekly Office Reporting Duty Rosters ({rosters.length})</h3>
          <div className="mt-2 space-y-2">
            {rosters.map((r) => (
              <div key={r.id} className="rounded-xl border border-slate-200 p-3 text-xs flex justify-between">
                <span><b>{r.title}</b> ({r.week_start_date} to {r.week_end_date})</span>
                <span className="font-mono">{r.status}</span>
              </div>
            ))}
          </div>
        </div>
      </div>
    </section>
  );
}
