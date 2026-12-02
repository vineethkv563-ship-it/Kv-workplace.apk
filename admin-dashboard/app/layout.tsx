import type { Metadata } from 'next';
import React from 'react';
import './globals.css';

export const metadata: Metadata = {
  title: 'KV Workplace — Centralized Backend Web Portal',
  description:
    'Multi-company Super Admin & Company Admin web portal with real-time Firebase Firestore phone sync and NestJS enterprise API integration.',
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body className="bg-slate-950 text-slate-100 antialiased">{children}</body>
    </html>
  );
}
