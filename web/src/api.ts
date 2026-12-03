import { fetchEventSource } from "@microsoft/fetch-event-source";
import { accessToken } from "./keycloak";

const API = import.meta.env.VITE_API_URL ?? "";

async function authenticatedHeaders(headers?: HeadersInit): Promise<Record<string, string>> {
  const result = new Headers(headers);
  result.set("Authorization", `Bearer ${await accessToken()}`);
  return Object.fromEntries(result.entries());
}

export async function getJson<T>(path: string): Promise<T> {
  const res = await fetch(`${API}${path}`, {
    headers: await authenticatedHeaders(),
  });
  if (!res.ok) throw new Error(await res.text());
  return res.json() as Promise<T>;
}

export async function sendJson<T>(path: string, method: string, body?: unknown): Promise<T> {
  const res = await fetch(`${API}${path}`, {
    method,
    headers: await authenticatedHeaders({ "Content-Type": "application/json" }),
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (!res.ok) throw new Error(await res.text());
  const text = await res.text();
  if (!text) return undefined as T;
  return JSON.parse(text) as T;
}

export async function graphql<T>(query: string, variables?: Record<string, unknown>): Promise<T> {
  const res = await fetch(`${API}/graphql`, {
    method: "POST",
    headers: await authenticatedHeaders({ "Content-Type": "application/json" }),
    body: JSON.stringify({ query, variables }),
  });
  if (!res.ok) throw new Error(await res.text());
  const json = await res.json();
  if (json.errors) throw new Error(json.errors[0].message);
  return json.data as T;
}

export async function streamJsonEvent<T>(
  path: string,
  eventName: string,
  onEvent: (data: T) => void,
  signal: AbortSignal,
): Promise<void> {
  await fetchEventSource(`${API}${path}`, {
    headers: await authenticatedHeaders(),
    signal,
    openWhenHidden: true,
    async onopen(response) {
      if (!response.ok) {
        throw new Error(`Flux sécurisé indisponible (HTTP ${response.status}).`);
      }
    },
    onmessage(message) {
      if (message.event === eventName && message.data) {
        onEvent(JSON.parse(message.data) as T);
      }
    },
  });
}

export type Patient = {
  ins: string;
  nom: string;
  prenom: string;
  telephone: string;
  email: string;
  adresse: string;
  ville: string;
  serviceHospitalier: string;
};

export function formatPatientLabel(ins: string, patients: readonly Patient[]): string {
  const patient = patients.find((entry) => entry.ins === ins);
  if (!patient) return `Patient non identifié · INS ${ins}`;

  const name = `${patient.prenom} ${patient.nom}`.trim();
  return name ? `${name} · INS ${ins}` : `Patient · INS ${ins}`;
}

export type Creneau = {
  id: string;
  specialite: string;
  praticien: string;
  debut: string;
  disponible: boolean;
};

export type RendezVous = {
  id: string;
  ins: string;
  creneauId: string;
  specialite: string;
  praticien: string;
  debut: string;
  motif: string;
  statut: string;
};

export type Ordonnance = {
  id: string;
  ins: string;
  date: string;
  praticien: string;
  medicaments: string[];
  renouvelable: string;
};

export type Dossier = {
  ins: string;
  nom: string;
  prenom: string;
  age: number;
  serviceHospitalier: string;
  pathologie: string;
  risque: string;
  profil: string;
  constantes?: {
    horodatage: string;
    frequenceCardiaque: number;
    saturation: number;
    tensionSys: number;
    tensionDia: number;
    temperature: number;
    frequenceRespiratoire: number;
    chuteDetectee: boolean;
  };
  alertes: {
    id: string;
    type: string;
    gravite: string;
    message: string;
    horodatage: string;
    news2Score: number;
    news2Complete: boolean;
    news2Details: string[];
  }[];
  traitements: { medicament: string; posologie: string; depuis: string }[];
  historiqueSoins: string[];
};
