import { initializeApp } from "firebase/app";
import { getAuth } from "firebase/auth";
import { getDatabase } from "firebase/database";

// La configuración de Firebase es pública por diseño. La seguridad real está
// en las reglas de la Realtime Database (firebase/database.rules.json).
export const firebaseConfig = {
  apiKey: "AIzaSyBvwRbW-JNuJnZhryp7bu81WZgN3bA7eCo",
  authDomain: "musicarecienteverbena.firebaseapp.com",
  databaseURL:
    "https://musicarecienteverbena-default-rtdb.europe-west1.firebasedatabase.app",
  projectId: "musicarecienteverbena",
  storageBucket: "musicarecienteverbena.firebasestorage.app",
  messagingSenderId: "1073446963891",
  appId: "1:1073446963891:web:7fbcdb9dfbbb394aab7ec6",
};

export const app = initializeApp(firebaseConfig);
export const auth = getAuth(app);
export const db = getDatabase(app);
