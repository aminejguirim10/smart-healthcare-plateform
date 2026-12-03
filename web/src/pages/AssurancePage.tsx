import { useEffect, useState } from "react";
import { Button, Dropdown, MessageBar, MessageBarBody, Option } from "@fluentui/react-components";
import { formatPatientLabel, getJson, sendJson, type Patient } from "../api";
import { currentPatientId, currentUserRole } from "../keycloak";

type Droits = {
  ins: string;
  immatriculation: string;
  codeVignette: string;
  regime: string;
  ald: boolean;
  tauxRemboursement: number;
  plafondAnnuel: number;
  droitsOuverts: boolean;
  motif: string;
};

type Feuille = {
  numeroFeuille: string;
  statut: string;
  montantEngage: number;
  montantRembourse: number;
  ticketModerateur: number;
  codeVignette: string;
  horodatage?: string;
};

type Comparaison = {
  ins: string;
  droitsActuels: Droits;
  droitsAnterieurs: Droits;
  ecartTaux: number;
  recommandation: string;
};

const ACTES = [
  { code: "CS", label: "CS · Consultation médecine générale (50 DT)", lettreCle: "CS", montant: 50 },
  { code: "CS-CARDIO", label: "CS-CARDIO · Consultation cardiologie (70 DT)", lettreCle: "CS", montant: 70 },
  { code: "GHS-URG", label: "GHS-URG · Nuitée d’hospitalisation (180 DT)", lettreCle: "GHS", montant: 180 },
];

const TND_FORMATTER = new Intl.NumberFormat("fr-TN", {
  minimumFractionDigits: 3,
  maximumFractionDigits: 3,
});
const formatTnd = (amount: number) => `${TND_FORMATTER.format(amount)} DT`;

export default function AssurancePage() {
  const isPatient = currentUserRole() === "patient";
  const [patients, setPatients] = useState<Patient[]>([]);
  const [ins, setIns] = useState(currentPatientId() ?? "");
  const [codeActe, setCodeActe] = useState("CS");
  const [droits, setDroits] = useState<Droits | null>(null);
  const [feuille, setFeuille] = useState<Feuille | null>(null);
  const [histo, setHisto] = useState<Feuille[]>([]);
  const [garanties, setGaranties] = useState<Comparaison | null>(null);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");
  const [historyLoaded, setHistoryLoaded] = useState(false);

  useEffect(() => {
    if (isPatient) return;
    getJson<Patient[]>("/api/patients")
      .then((availablePatients) => {
        setPatients(availablePatients);
        setIns((current) =>
          availablePatients.some((patient) => patient.ins === current)
            ? current
            : availablePatients[0]?.ins ?? "",
        );
      })
      .catch((loadError: unknown) => {
        setError(loadError instanceof Error
          ? `Impossible de charger les patients : ${loadError.message}`
          : "Impossible de charger les patients.");
      });
  }, [isPatient]);

  async function run<T>(fn: () => Promise<T>, setter: (v: T) => void, successMessage: string): Promise<boolean> {
    setError("");
    setSuccess("");
    setHistoryLoaded(false);
    try {
      setter(await fn());
      setSuccess(successMessage);
      return true;
    } catch (e) {
      setError(String((e as Error).message));
      return false;
    }
  }

  return (
    <div className="space-y-6">
      <header className="border-b border-line pb-5">
        <h1 className="text-2xl md:text-3xl font-medium tracking-tight">
          {isPatient ? "Mes droits et remboursements" : "Droits et soins du patient"}
        </h1>
        <p className="mt-2 max-w-[65ch] text-mute">
          {isPatient
            ? "Consultez la prise en charge de vos soins et les documents enregistrés."
            : "Vérifiez les droits avant un soin, puis consultez ou enregistrez les documents associés."}
        </p>
      </header>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-3 max-w-2xl">
        {!isPatient && (
          <label className="flex flex-col gap-1 text-sm">
            Patient concerné
            <Dropdown
              value={patients.some((patient) => patient.ins === ins)
                ? formatPatientLabel(ins, patients)
                : "Choisir un patient"}
              selectedOptions={ins ? [ins] : []}
              onOptionSelect={(_, data) => {
                setIns(data.optionValue ?? "");
                setDroits(null);
                setFeuille(null);
                setHisto([]);
                setHistoryLoaded(false);
                setGaranties(null);
                setSuccess("");
              }}
              aria-label="Choisir le patient concerné"
            >
              {patients.map((patient) => (
                <Option key={patient.ins} value={patient.ins} text={formatPatientLabel(patient.ins, patients)}>
                  {formatPatientLabel(patient.ins, patients)}
                </Option>
              ))}
            </Dropdown>
          </label>
        )}
        {!isPatient && (
          <label className="flex flex-col gap-1 text-sm">
            Soin concerné
            <Dropdown
              value={ACTES.find((a) => a.code === codeActe)?.label ?? codeActe}
              selectedOptions={[codeActe]}
              onOptionSelect={(_, data) => {
                setCodeActe(data.optionValue ?? "CS");
                setDroits(null);
                setSuccess("");
              }}
              aria-label="Choisir le soin concerné"
            >
              {ACTES.map((a) => (
                <Option key={a.code} value={a.code} text={a.label}>
                  {a.label}
                </Option>
              ))}
            </Dropdown>
          </label>
        )}
      </div>

      <div className="flex flex-wrap gap-2">
        <Button
          appearance="primary"
          onClick={() =>
            run(
              () =>
                getJson<Droits>(
                  `/api/orchestrateur/soap/droits/${encodeURIComponent(ins)}?codeActe=${encodeURIComponent(codeActe)}`
                ),
              setDroits,
              "Les droits du patient ont été chargés."
            )
          }
          disabled={!ins}
        >
          Vérifier la prise en charge
        </Button>
        {!isPatient && (
          <Button
            appearance="outline"
            onClick={() => {
              const acte = ACTES.find((a) => a.code === codeActe) ?? ACTES[0];
              return run(
                () =>
                  sendJson<Feuille>(`/api/orchestrateur/soap/feuille/${encodeURIComponent(ins)}`, "POST", {
                    codeActe: acte.code,
                    libelle: acte.label,
                    lettreCle: acte.lettreCle,
                    coefficient: 1,
                    montant: acte.montant,
                    dateActe: new Date().toISOString().slice(0, 10),
                    praticien: "Dr Salma Ben Youssef",
                  }),
                  setFeuille,
                  "Le document de soin a été enregistré."
              );
            }}
          >
            Enregistrer un soin réalisé
          </Button>
        )}
        <Button
          appearance="outline"
          onClick={() =>
            run(async () => {
              const h = await getJson<{ feuilles: Feuille[] }>(
                `/api/orchestrateur/soap/historique/${encodeURIComponent(ins)}`
              );
              return [...(h.feuilles ?? [])].sort(
                (a, b) => Date.parse(b.horodatage ?? "") - Date.parse(a.horodatage ?? ""),
              );
            }, setHisto, "L’historique des soins a été chargé.")
              .then((loaded) => setHistoryLoaded(loaded))
          }
          disabled={!ins}
        >
          Voir les soins enregistrés
        </Button>
        <Button
          appearance="outline"
          onClick={() =>
            run(
              () => getJson<Comparaison>(`/api/orchestrateur/soap/garanties/${encodeURIComponent(ins)}`),
              setGaranties,
              "La comparaison des garanties a été chargée."
            )
          }
          disabled={!ins}
        >
          Comparer avec la période précédente
        </Button>
      </div>

      {error && (
        <MessageBar intent="error">
          <MessageBarBody>Impossible de terminer cette action. {error}</MessageBarBody>
        </MessageBar>
      )}
      {success && (
        <MessageBar intent="success">
          <MessageBarBody>{success}</MessageBarBody>
        </MessageBar>
      )}

      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        {droits && (
          <article className="border border-line bg-panel p-4 text-sm space-y-1">
            <h2 className="text-lg font-medium">Prise en charge</h2>
            <p>Immatriculation {droits.immatriculation}</p>
            <p>Vignette {droits.codeVignette}</p>
            <p>
              {droits.regime} · taux {droits.tauxRemboursement}% {droits.ald ? "· ALD" : ""}
            </p>
            <p className={droits.droitsOuverts ? "text-ok" : "text-warn"}>{droits.motif}</p>
            <p>Plafond annuel indicatif (soins ambulatoires, base sans personne à charge) : {formatTnd(droits.plafondAnnuel)}</p>
          </article>
        )}
        {feuille && (
          <article className="border border-line bg-panel p-4 text-sm space-y-1">
            <h2 className="text-lg font-medium">Document de soin {feuille.numeroFeuille}</h2>
            <p>Statut {feuille.statut}</p>
            <p>Engagé {formatTnd(feuille.montantEngage)} · remboursé {formatTnd(feuille.montantRembourse)}</p>
            <p>Ticket modérateur {formatTnd(feuille.ticketModerateur)}</p>
          </article>
        )}
      </div>

      {histo.length > 0 && (
        <section className="border border-line bg-panel">
          <h2 className="border-b border-line px-4 py-3 text-lg font-medium">Soins enregistrés</h2>
          <ul className="divide-y divide-line text-sm">
            {histo.map((f) => (
              <li key={f.numeroFeuille} className="px-4 py-3">
                {f.numeroFeuille} · {f.statut} · {formatTnd(f.montantRembourse)} remboursés
              </li>
            ))}
          </ul>
        </section>
      )}
      {historyLoaded && histo.length === 0 && (
        <p className="border border-line bg-panel px-4 py-4 text-sm text-mute">
          Aucun document de soin n’est enregistré pour ce dossier.
        </p>
      )}

      {garanties && (
        <article className="border border-line bg-panel p-4 text-sm space-y-2">
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <h2 className="font-medium">Comparaison des garanties</h2>
            <span className="font-mono text-xs text-teal">
              Écart de taux : {garanties.ecartTaux > 0 ? `+${garanties.ecartTaux}%` : `${garanties.ecartTaux}%`}
            </span>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            <div className="border border-line p-3">
              <div className="text-xs text-mute">Période actuelle</div>
              <div className="font-medium">{garanties.droitsActuels?.regime}</div>
              <div>Taux : {garanties.droitsActuels?.tauxRemboursement}%</div>
            </div>
            <div className="border border-line p-3">
              <div className="text-xs text-mute">Période antérieure</div>
              <div className="font-medium">{garanties.droitsAnterieurs?.regime}</div>
              <div>Taux : {garanties.droitsAnterieurs?.tauxRemboursement}%</div>
            </div>
          </div>
          <p className="text-mute">{garanties.recommandation}</p>
        </article>
      )}
    </div>
  );
}
