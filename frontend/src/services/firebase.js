import { getApps, initializeApp } from 'firebase/app'
import { getAuth } from 'firebase/auth'

const firebaseConfig = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY,
  authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN,
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID,
  storageBucket: import.meta.env.VITE_FIREBASE_STORAGE_BUCKET,
  messagingSenderId: import.meta.env.VITE_FIREBASE_MESSAGING_SENDER_ID,
  appId: import.meta.env.VITE_FIREBASE_APP_ID,
}

const requiredConfig = ['apiKey', 'authDomain', 'projectId', 'appId']
export const firebaseConfigured = requiredConfig.every((key) => Boolean(firebaseConfig[key]))

const firebaseApp = firebaseConfigured
  ? getApps().find((app) => app.name === 'hair') ?? initializeApp(firebaseConfig, 'hair')
  : null

export const auth = firebaseApp ? getAuth(firebaseApp) : null
if (auth) auth.languageCode = 'es'
