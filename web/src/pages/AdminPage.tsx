import { useCallback, useEffect, useState } from "react";
import {
  Badge,
  Button,
  Dropdown,
  Input,
  MessageBar,
  MessageBarBody,
  Option,
  Skeleton,
  SkeletonItem,
} from "@fluentui/react-components";
import { ArrowSquareOut, ArrowsClockwise, Gauge, UserPlus } from "@phosphor-icons/react";
import { getJson, sendJson } from "../api";


type ScrapeTarget = {
  labels: Record<string, string>;
  scrapeUrl: string;
  health: "up" | "down" | "unknown";
  lastScrape: string;
  lastError: string;
};

type PrometheusTargetsResponse = {
  status: string;
  data: {
    activeTargets: ScrapeTarget[];
  };
};

type AccountRole = "patient" | "clinician" | "admin";

type AdminAccount = {
  id: string;
  username: string;
  email: string;
  firstName: string;
  lastName: string;
  enabled: boolean;
  role: AccountRole | "unknown";
  patientIds: string[];
};

type AccountForm = {
  username: string;
  email: string;
  firstName: string;
  lastName: string;
  role: AccountRole;
  patientIds: string[];
  initialPassword: string;
};

const GRAFANA_URL = import.meta.env.VITE_GRAFANA_URL ?? "http://localhost:9001";
const PROMETHEUS_URL = import.meta.env.VITE_PROMETHEUS_URL ?? "http://localhost:9090";
const ROLES: { value: AccountRole; label: string }[] = [
  { value: "patient", label: "Patient" },
  { value: "clinician", label: "Professionnel de santé" },
  { value: "admin", label: "Administrateur" },
];

const EMPTY_ACCOUNT_FORM: AccountForm = {
  username: "",
  email: "",
  firstName: "",
  lastName: "",
  role: "clinician",
  patientIds: [],
  initialPassword: "",
};

function messageOf(error: unknown) {
  return error instanceof Error ? error.message : "Une erreur inattendue s’est produite.";
}

function selectedRole(value: string | undefined): AccountRole {
  return ROLES.find((role) => role.value === value)?.value ?? "clinician";
}

function formatTime(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "—" : date.toLocaleTimeString("fr-FR");
}

export default function AdminPage() {
  const [targets, setTargets] = useState<ScrapeTarget[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [updatedAt, setUpdatedAt] = useState<number | null>(null);
  const [accounts, setAccounts] = useState<AdminAccount[]>([]);
  const [patientIds, setPatientIds] = useState<string[]>([]);
  const [accountsLoading, setAccountsLoading] = useState(true);
  const [accountsError, setAccountsError] = useState("");
  const [accountNotice, setAccountNotice] = useState("");
  const [accountBusy, setAccountBusy] = useState(false);
  const [accountForm, setAccountForm] = useState<AccountForm>(EMPTY_ACCOUNT_FORM);

  const refresh = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const response = await getJson<PrometheusTargetsResponse>("/api/admin/monitoring/targets");
      if (response.status !== "success" || !Array.isArray(response.data?.activeTargets)) {
        throw new Error("Prometheus n’a pas pu fournir l’état des services.");
      }
      setTargets(response.data.activeTargets);
      setUpdatedAt(Date.now());
    } catch (loadError: unknown) {
      setError(loadError instanceof Error
        ? loadError.message
        : "Impossible de charger l’état des services.");
    } finally {
      setLoading(false);
    }
  }, []);

  const refreshAccounts = useCallback(async () => {
    setAccountsLoading(true);
    setAccountsError("");
    try {
      const [accountList, configuredIds] = await Promise.all([
        getJson<AdminAccount[]>("/api/admin/users"),
        getJson<string[]>("/api/admin/patient-ids"),
      ]);
      setAccounts(accountList);
      setPatientIds(configuredIds);
    } catch (loadError: unknown) {
      setAccountsError(messageOf(loadError));
    } finally {
      setAccountsLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
    void refreshAccounts();
  }, [refresh, refreshAccounts]);

  async function createAccount(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setAccountBusy(true);
    setAccountsError("");
    setAccountNotice("");
    try {
      await sendJson<AdminAccount>("/api/admin/users", "POST", accountForm);
      setAccountForm(EMPTY_ACCOUNT_FORM);
      setAccountNotice("Le compte a été créé. L’utilisateur devra définir un nouveau mot de passe à sa première connexion.");
      await refreshAccounts();
    } catch (createError: unknown) {
      setAccountsError(messageOf(createError));
    } finally {
      setAccountBusy(false);
    }
  }


  async function toggleAccount(account: AdminAccount) {
    if (account.role === "unknown") return;
    setAccountBusy(true);
    setAccountsError("");
    setAccountNotice("");
    try {
      await sendJson<AdminAccount>(`/api/admin/users/${encodeURIComponent(account.id)}`, "PATCH", {
        enabled: !account.enabled,
        role: account.role,
        patientIds: account.patientIds,
      });
      setAccountNotice(account.enabled ? "Le compte a été désactivé." : "Le compte a été réactivé.");
      await refreshAccounts();
    } catch (updateError: unknown) {
      setAccountsError(messageOf(updateError));
    } finally {
      setAccountBusy(false);
    }
  }

  const healthyCount = targets.filter((target) => target.health === "up").length;
  const unavailableCount = targets.length - healthyCount;
  const patientNameById = new Map<string, string>();
  accounts.forEach((account) => {
    if (account.role !== "patient") return;
    const name = `${account.firstName} ${account.lastName}`.trim();
    if (!name) return;
    account.patientIds.forEach((id) => patientNameById.set(id, name));
  });
  const formatScopedPatient = (id: string) => {
    const name = patientNameById.get(id);
    return name ? `${name} · INS ${id}` : `Nom indisponible · INS ${id}`;
  };

  return (
    <div className="space-y-6">
      <header className="border-b border-line pb-5">
        <h1 className="text-2xl md:text-3xl font-medium tracking-tight">Administration de la plateforme</h1>
        <p className="mt-2 max-w-[65ch] text-mute">
          Gérez les comptes et leurs autorisations, puis vérifiez les services.
          Vous ne pouvez pas consulter les dossiers médicaux depuis cet espace.
        </p>
      </header>

      <section className="space-y-4 border border-line bg-panel p-5" aria-labelledby="accounts-heading">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 id="accounts-heading" className="text-lg font-medium">Comptes et autorisations</h2>
            <p className="mt-1 text-sm text-mute">
              Créez des comptes, attribuez un rôle et limitez l’accès professionnel aux identifiants synthétiques nécessaires.
            </p>
          </div>
          <Button
            appearance="outline"
            icon={<ArrowsClockwise size={18} />}
            onClick={() => void refreshAccounts()}
            disabled={accountsLoading || accountBusy}
          >
            Actualiser les comptes
          </Button>
        </div>

        {accountsError && (
          <MessageBar intent="error">
            <MessageBarBody>
              La gestion des comptes n’est pas disponible. Vérifiez le client d’administration Keycloak et réessayez.
              {" "}{accountsError}
            </MessageBarBody>
          </MessageBar>
        )}
        {accountNotice && (
          <MessageBar intent="success">
            <MessageBarBody>{accountNotice}</MessageBarBody>
          </MessageBar>
        )}

        <form onSubmit={createAccount} className="grid gap-3 border border-line p-4 md:grid-cols-2">
          <h3 className="md:col-span-2 font-medium">Créer un compte</h3>
          <label className="flex flex-col gap-1 text-sm">
            Nom d’utilisateur
            <Input
              value={accountForm.username}
              onChange={(_, data) => setAccountForm((form) => ({ ...form, username: data.value }))}
              autoComplete="off"
              required
              minLength={3}
              maxLength={64}
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Adresse e-mail
            <Input
              type="email"
              value={accountForm.email}
              onChange={(_, data) => setAccountForm((form) => ({ ...form, email: data.value }))}
              autoComplete="off"
              required
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Prénom
            <Input
              value={accountForm.firstName}
              onChange={(_, data) => setAccountForm((form) => ({ ...form, firstName: data.value }))}
              required
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Nom
            <Input
              value={accountForm.lastName}
              onChange={(_, data) => setAccountForm((form) => ({ ...form, lastName: data.value }))}
              required
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Rôle
            <Dropdown
              value={ROLES.find((role) => role.value === accountForm.role)?.label ?? ""}
              selectedOptions={[accountForm.role]}
              onOptionSelect={(_, data) => setAccountForm((form) => ({
                ...form,
                role: selectedRole(data.optionValue),
                patientIds: [],
              }))}
              aria-label="Rôle du nouveau compte"
            >
              {ROLES.map((role) => (
                <Option key={role.value} value={role.value} text={role.label}>{role.label}</Option>
              ))}
            </Dropdown>
          </label>
          {accountForm.role !== "admin" && (
            <label className="flex flex-col gap-1 text-sm">
              {accountForm.role === "patient" ? "Identifiant patient associé" : "Patients accessibles"}
              <Dropdown
                multiselect={accountForm.role === "clinician"}
                value={accountForm.patientIds.map(formatScopedPatient).join(", ") || "Sélectionner un ou plusieurs patients"}
                selectedOptions={accountForm.patientIds}
                onOptionSelect={(_, data) => setAccountForm((form) => ({
                  ...form,
                  patientIds: data.selectedOptions,
                }))}
                aria-label="Patients associés et autorisés"
              >
                {patientIds.map((id) => (
                  <Option key={id} value={id} text={formatScopedPatient(id)}>
                    {formatScopedPatient(id)}
                  </Option>
                ))}
              </Dropdown>
              <span className="text-xs text-mute">
                Les noms sont repris des comptes patient associés ; sinon l’INS reste indiqué sans nom.
              </span>
            </label>
          )}
          <label className="flex flex-col gap-1 text-sm">
            Mot de passe temporaire
            <Input
              type="password"
              value={accountForm.initialPassword}
              onChange={(_, data) => setAccountForm((form) => ({ ...form, initialPassword: data.value }))}
              autoComplete="new-password"
              required
              minLength={12}
            />
            <span className="text-xs text-mute">12 caractères minimum; le changement est imposé à la première connexion.</span>
          </label>
          <div className="flex items-end md:col-span-2">
            <Button
              type="submit"
              appearance="primary"
              icon={<UserPlus size={18} />}
              disabled={accountBusy || patientIds.length === 0 && accountForm.role !== "admin"}
            >
              {accountBusy ? "Enregistrement…" : "Créer le compte"}
            </Button>
          </div>
        </form>

        <div>
          <h3 className="mb-2 font-medium">Comptes existants</h3>
          {accountsLoading && accounts.length === 0 && (
            <Skeleton aria-label="Chargement des comptes">
              <SkeletonItem />
              <SkeletonItem className="mt-3" />
            </Skeleton>
          )}
          {!accountsLoading && accounts.length === 0 && !accountsError && (
            <p className="border border-line px-4 py-4 text-sm text-mute">Aucun compte applicatif trouvé.</p>
          )}
          {accounts.length > 0 && (
            <ul className="divide-y divide-line border border-line">
              {accounts.map((account) => (
                <li key={account.id} className="flex flex-wrap items-center gap-3 px-4 py-3">
                  <div className="min-w-52 flex-1">
                    <p className="font-medium">{account.firstName} {account.lastName} <span className="text-mute">({account.username})</span></p>
                    <p className="text-sm text-mute">{account.email}</p>
                    {account.patientIds.length > 0 && (
                      <p className="mt-1 text-xs text-mute">
                        Patients autorisés : {account.patientIds.map(formatScopedPatient).join(", ")}
                      </p>
                    )}
                  </div>
                  <Badge appearance="outline">{ROLES.find((role) => role.value === account.role)?.label ?? "Sans rôle"}</Badge>
                  <Badge appearance="tint" color={account.enabled ? "success" : "danger"}>
                    {account.enabled ? "Actif" : "Désactivé"}
                  </Badge>

                  <Button
                    appearance="outline"
                    onClick={() => void toggleAccount(account)}
                    disabled={accountBusy || account.role === "unknown"}
                  >
                    {account.enabled ? "Désactiver" : "Réactiver"}
                  </Button>
                </li>
              ))}
            </ul>
          )}
        </div>


      </section>

      <section className="border border-line bg-panel p-5" aria-labelledby="service-status-heading">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <h2 id="service-status-heading" className="text-lg font-medium">Disponibilité des services</h2>
            <p className="mt-1 text-sm text-mute">
              État observé par Prometheus lors de la dernière collecte.
              {updatedAt && ` Actualisé à ${new Date(updatedAt).toLocaleTimeString("fr-FR")}.`}
            </p>
          </div>
          <Button
            appearance="outline"
            icon={<ArrowsClockwise size={18} />}
            onClick={() => void refresh()}
            disabled={loading}
          >
            {loading ? "Actualisation…" : "Actualiser"}
          </Button>
        </div>

        {error && (
          <MessageBar className="mt-4" intent="error">
            <MessageBarBody>
              Impossible de récupérer les cibles Prometheus. Vérifiez que Prometheus est démarré, puis réessayez.
              {" "}{error}
            </MessageBarBody>
          </MessageBar>
        )}

        {loading && targets.length === 0 && (
          <div className="mt-4 space-y-3" aria-label="Chargement des services">
            <Skeleton>
              <SkeletonItem />
              <SkeletonItem className="mt-3" />
              <SkeletonItem className="mt-3" />
            </Skeleton>
          </div>
        )}

        {!loading && !error && targets.length === 0 && (
          <p className="mt-4 border border-line px-4 py-4 text-sm text-mute">
            Prometheus n’a pas encore détecté de service. Vérifiez sa configuration de collecte.
          </p>
        )}

        {targets.length > 0 && (
          <>
            <div className="mt-4 flex flex-wrap gap-2 text-sm" role="status">
              <Badge appearance="tint" color="success">{healthyCount} disponible(s)</Badge>
              {unavailableCount > 0 && (
                <Badge appearance="tint" color="danger">{unavailableCount} à vérifier</Badge>
              )}
            </div>
            <ul className="mt-4 divide-y divide-line border border-line">
              {targets.map((target) => {
                const serviceName = target.labels.instance ?? target.labels.job ?? target.scrapeUrl;
                const isHealthy = target.health === "up";
                return (
                  <li key={`${target.scrapeUrl}-${serviceName}`} className="flex flex-wrap items-center gap-3 px-4 py-3">
                    <Gauge size={18} className="text-teal" aria-hidden="true" />
                    <span className="min-w-40 flex-1 font-medium">{serviceName}</span>
                    <span className="text-sm text-mute">Collecté à {formatTime(target.lastScrape)}</span>
                    <Badge appearance="tint" color={isHealthy ? "success" : "danger"}>
                      {isHealthy ? "Disponible" : "Indisponible"}
                    </Badge>
                    {!isHealthy && target.lastError && (
                      <p className="basis-full text-sm text-warn">{target.lastError}</p>
                    )}
                  </li>
                );
              })}
            </ul>
          </>
        )}
      </section>

      <section aria-labelledby="monitoring-tools-heading">
        <h2 id="monitoring-tools-heading" className="text-lg font-medium">Outils de supervision</h2>
        <div className="mt-3 flex flex-wrap gap-3">
          <a
            href={GRAFANA_URL}
            target="_blank"
            rel="noreferrer"
            className="inline-flex min-h-11 items-center gap-2 border border-line bg-panel px-4 py-2 font-medium hover:bg-paper focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
          >
            Ouvrir Grafana <ArrowSquareOut size={18} aria-hidden="true" />
          </a>
          <a
            href={`${PROMETHEUS_URL}/targets`}
            target="_blank"
            rel="noreferrer"
            className="inline-flex min-h-11 items-center gap-2 border border-line bg-panel px-4 py-2 font-medium hover:bg-paper focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
          >
            Ouvrir les cibles Prometheus <ArrowSquareOut size={18} aria-hidden="true" />
          </a>
        </div>
      </section>
    </div>
  );
}
