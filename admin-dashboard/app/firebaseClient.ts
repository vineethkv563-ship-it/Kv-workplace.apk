'use client';

import { FirebaseApp, getApps, initializeApp } from 'firebase/app';
import {
  Auth,
  GoogleAuthProvider,
  User,
  getAuth,
  signInWithPopup,
  signOut,
} from 'firebase/auth';
import { Firestore, getFirestore } from 'firebase/firestore';

export const DEFAULT_FIRESTORE_DATABASE_ID =
  process.env.NEXT_PUBLIC_FIREBASE_DATABASE_ID ||
  'ai-studio-android-kvworkpl-9e587ff8-d3bd-42df-a9d4-41ee5337cbf9';

export interface FirebaseWebServices {
  app: FirebaseApp;
  auth: Auth;
  db: Firestore;
  databaseId: string;
  projectId: string;
}

const firebaseConfig = {
  apiKey: process.env.NEXT_PUBLIC_FIREBASE_API_KEY?.trim() || '',
  authDomain:
    process.env.NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN?.trim() ||
    'gen-lang-client-0666566703.firebaseapp.com',
  projectId:
    process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID?.trim() ||
    'gen-lang-client-0666566703',
  storageBucket:
    process.env.NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET?.trim() ||
    'gen-lang-client-0666566703.firebasestorage.app',
  messagingSenderId:
    process.env.NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID?.trim() ||
    '912637838263',
  appId: process.env.NEXT_PUBLIC_FIREBASE_APP_ID?.trim() || '',
};

let cachedServices: FirebaseWebServices | null = null;

export function isFirebaseWebConfigured(): boolean {
  return Boolean(
    firebaseConfig.apiKey &&
      firebaseConfig.projectId &&
      firebaseConfig.appId,
  );
}

export function getFirebaseMissingEnvKeys(): string[] {
  const missing: string[] = [];
  if (!firebaseConfig.apiKey) missing.push('NEXT_PUBLIC_FIREBASE_API_KEY');
  if (!firebaseConfig.appId) missing.push('NEXT_PUBLIC_FIREBASE_APP_ID');
  if (!firebaseConfig.projectId) missing.push('NEXT_PUBLIC_FIREBASE_PROJECT_ID');
  return missing;
}

export function getFirebaseServices(): FirebaseWebServices | null {
  if (typeof window === 'undefined') return null;
  if (!isFirebaseWebConfigured()) return null;
  if (cachedServices) return cachedServices;

  const app = getApps().length > 0 ? getApps()[0] : initializeApp(firebaseConfig);
  const auth = getAuth(app);
  const db = getFirestore(app, DEFAULT_FIRESTORE_DATABASE_ID);

  cachedServices = {
    app,
    auth,
    db,
    databaseId: DEFAULT_FIRESTORE_DATABASE_ID,
    projectId: firebaseConfig.projectId,
  };
  return cachedServices;
}

export async function signInWithGooglePopup(): Promise<User> {
  const services = getFirebaseServices();
  if (!services) {
    throw new Error(
      `Firebase web config missing (${getFirebaseMissingEnvKeys().join(', ')}). Set them in admin-dashboard/.env.local.`,
    );
  }
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({ prompt: 'select_account' });
  const result = await signInWithPopup(services.auth, provider);
  return result.user;
}

export async function signOutFirebase(): Promise<void> {
  const services = getFirebaseServices();
  if (!services) return;
  await signOut(services.auth);
}
