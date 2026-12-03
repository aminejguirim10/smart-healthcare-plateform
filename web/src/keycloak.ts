import Keycloak from "keycloak-js";

const keycloakUrl = import.meta.env.VITE_KEYCLOAK_URL ?? "http://localhost:8180";
const keycloakRealm = import.meta.env.VITE_KEYCLOAK_REALM ?? "chu-atlas-demo";
const keycloakClientId = import.meta.env.VITE_KEYCLOAK_CLIENT_ID ?? "chu-atlas-web";

export const keycloak = new Keycloak({
  url: keycloakUrl,
  realm: keycloakRealm,
  clientId: keycloakClientId,
});

export type AppRole = "admin" | "clinician" | "patient" | "unknown";

type UserClaims = {
  preferred_username?: string;
  patient_id?: string;
  realm_access?: { roles?: string[] };
};

function userClaims(): UserClaims {
  return keycloak.tokenParsed as UserClaims | undefined ?? {};
}

export function currentUserRole(): AppRole {
  const roles = userClaims().realm_access?.roles ?? [];
  if (roles.includes("admin")) return "admin";
  if (roles.includes("clinician")) return "clinician";
  if (roles.includes("patient")) return "patient";
  return "unknown";
}

export function currentPatientId(): string | null {
  const patientId = userClaims().patient_id;
  return typeof patientId === "string" && patientId.length > 0 ? patientId : null;
}

export function currentUsername(): string {
  return userClaims().preferred_username ?? "Utilisateur connecté";
}

export async function accessToken(): Promise<string> {
  if (!keycloak.authenticated) {
    throw new Error("Votre session a expiré. Veuillez vous reconnecter.");
  }
  try {
    await keycloak.updateToken(30);
  } catch {
    await keycloak.login();
    throw new Error("Session expirée : reconnexion en cours.");
  }
  if (!keycloak.token) {
    throw new Error("Keycloak n'a pas fourni de jeton d'accès.");
  }
  return keycloak.token;
}
