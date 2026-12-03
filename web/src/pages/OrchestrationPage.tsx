import { useEffect, useRef, useState } from "react";
import { Badge, Button, Dropdown, MessageBar, MessageBarBody, Option } from "@fluentui/react-components";
import { useSearchParams } from "react-router-dom";
import { formatPatientLabel, getJson, sendJson, streamJsonEvent, type Patient } from "../api";

type Etape = {
  ordre: number;
  protocole: string;
  action: string;
  statut: string;
  detail?: unknown;
};

type Dossier = {
  ins: string;
  workflow: string;
  executionStatus?: string;
  alertId?: string;
  recovery?: string;
  etapes?: Etape[];
  ambulance?: { id: string; statut: string; etaMinutes: string };
  fiche?: {
    data?: {
      ficheIntervention?: {
        priorite: string;
        synthese: string;
        constantes?: { frequenceCardiaque: number; saturation: number; chuteDetectee: boolean };
        alertesRecentes: {
          id: string;
          type: string;
          gravite: string;
          message: string;
          news2Score: number;
          news2Complete: boolean;
          news2Details: string[];
        }[];
        patient: {
          nom: string;
          prenom: string;
          pathologie: string;
          traitements: { medicament: string; posologie: string }[];
        };
      };
    };
  };
};

export default function OrchestrationPage() {
  const [searchParams] = useSearchParams();
  const requestedPatient = searchParams.get("ins") ?? "";
  const [patients, setPatients] = useState<Patient[]>([]);
  const [ins, setIns] = useState(requestedPatient);
  const [current, setCurrent] = useState<Dossier | null>(null);
  const [journal, setJournal] = useState<Dossier[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const fiche = current?.fiche?.data?.ficheIntervention;
  const selectedPatient = patients.find((patient) => patient.ins === ins);
  const selectedIns = useRef(ins);

  useEffect(() => {
    selectedIns.current = ins;
  }, [ins]);

  useEffect(() => {
    let active = true;
    setCurrent(null);
    setError("");
    getJson<Patient[]>("/api/patients")
      .then((availablePatients) => {
        if (!active) return;
        setPatients(availablePatients);
        const requestedPatientIsAccessible = availablePatients.some((patient) => patient.ins === requestedPatient);
        const selectedPatient = requestedPatient
          ? requestedPatientIsAccessible ? requestedPatient : ""
          : availablePatients[0]?.ins ?? "";
        setIns(selectedPatient);
        if (!selectedPatient) {
          setError(requestedPatient
            ? "Le dossier demandé n’est pas accessible à votre compte."
            : "Aucun patient n’est accessible à ce compte.");
        }
      })
      .catch((loadError: unknown) => {
        if (active) {
          setError(loadError instanceof Error
            ? `Impossible de charger la liste des patients : ${loadError.message}`
            : "Impossible de charger la liste des patients.");
        }
      });
    return () => {
      active = false;
    };
  }, [requestedPatient]);

  useEffect(() => {
    const controller = new AbortController();
    getJson<Dossier[]>("/api/orchestrateur/journal")
      .then((entries) => setJournal(entries))
      .catch((journalError: unknown) => {
        setError(journalError instanceof Error
          ? `Impossible de charger le journal : ${journalError.message}`
          : "Impossible de charger le journal.");
      });
    streamJsonEvent<Dossier>(
      "/api/orchestrateur/stream",
      "prise-en-charge",
      (data) => {
        setJournal((entries) => [
          data,
          ...(data.alertId
            ? entries.filter((entry) => entry.alertId !== data.alertId)
            : entries),
        ]);
        if (data.ins === selectedIns.current) setCurrent(data);
      },
      controller.signal,
    ).catch((streamError: unknown) => {
      if (!controller.signal.aborted) {
        setError(String(streamError));
      }
    });
    return () => controller.abort();
  }, []);

  async function run() {
    setBusy(true);
    setError("");
    try {
      const r = await sendJson<Dossier>(`/api/orchestrateur/prise-en-charge/${ins}`, "POST", {
        id: `AL-MANUEL-${crypto.randomUUID()}`,
        type: "SIMULATION",
        severity: "CRITIQUE",
        message: "Déclenchement depuis le poste de régulation",
        vitals: { heartRate: 142, spo2: 86, systolic: 188, diastolic: 110, temperature: 37.8, respiratoryRate: 28 },
      });
      setCurrent(r);
      setJournal((entries) => [
        r,
        ...entries.filter((entry) => entry.alertId !== r.alertId),
      ]);
    } catch (e) {
      setError(String((e as Error).message));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-6">
      <header className="border-b border-line pb-5">
        <h1 className="text-2xl md:text-3xl font-medium tracking-tight">Prise en charge automatisée</h1>
        <p className="mt-2 max-w-[65ch] text-mute">
          Choisissez un patient et lancez une simulation pour vérifier les droits, organiser l’intervention
          et réunir les informations de suivi.
        </p>
      </header>

      <section className="max-w-3xl border border-line bg-panel p-5">
        <h2 className="text-lg font-medium">Démarrer une simulation</h2>
        <p className="mt-1 text-sm text-mute">
          Cette démonstration crée une mission d’ambulance et un document de soin dans les données du projet.
        </p>
        <div className="mt-4 flex flex-wrap items-end gap-3">
        <label className="flex flex-col gap-1 text-sm">
          Patient concerné
          <Dropdown
            value={selectedPatient ? formatPatientLabel(ins, patients) : "Choisir un patient"}
            selectedOptions={ins ? [ins] : []}
            onOptionSelect={(_, data) => {
              setIns(data.optionValue ?? "");
              setCurrent(null);
              setError("");
            }}
            aria-label="Choisir le patient pour la simulation"
            disabled={patients.length === 0}
          >
            {patients.map((patient) => (
              <Option key={patient.ins} value={patient.ins} text={formatPatientLabel(patient.ins, patients)}>
                {formatPatientLabel(patient.ins, patients)}
              </Option>
            ))}
          </Dropdown>
        </label>
        <Button
          appearance="primary"
          onClick={run}
          disabled={busy || !ins}
        >
          {busy ? "Simulation en cours…" : "Lancer la simulation"}
        </Button>
        </div>
      </section>
      {error && (
        <MessageBar intent="error">
          <MessageBarBody>{error}</MessageBarBody>
        </MessageBar>
      )}

      {current && current.etapes && (
        <section aria-labelledby="workflow-status-heading">
          <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 id="workflow-status-heading" className="text-lg font-medium">État de la prise en charge</h2>
              <p className="mt-1 text-sm text-mute">Les étapes apparaissent au fur et à mesure de leur exécution.</p>
            </div>
            <Badge
              appearance="tint"
              color={current.executionStatus === "TERMINE" ? "success" : current.executionStatus === "DEGRADE" ? "danger" : "warning"}
            >
              {current.executionStatus === "TERMINE"
                ? "Terminée"
                : current.executionStatus === "DEGRADE"
                  ? "À vérifier"
                  : "En cours"}
            </Badge>
          </div>
          <ol className="space-y-2">
            {current.etapes.map((step) => (
              <li key={step.ordre} className="flex flex-wrap items-center gap-3 border border-line bg-panel px-4 py-3">
                <Badge appearance="outline">{step.protocole}</Badge>
                <span className="flex-1 text-sm">{step.action}</span>
                <Badge
                  appearance="tint"
                  color={step.statut === "OK" || step.statut === "TERMINE" ? "success" : step.statut === "ERREUR" ? "danger" : "warning"}
                >
                  {step.statut.replaceAll("_", " ")}
                </Badge>
              </li>
            ))}
          </ol>
          {current.recovery && (
            <MessageBar className="mt-3" intent="warning">
              <MessageBarBody>{current.recovery}</MessageBarBody>
            </MessageBar>
          )}
        </section>
      )}

      {current?.ambulance && (
        <section className="border-l-4 border-teal bg-panel p-4">
          <h2 className="font-medium">Intervention organisée</h2>
          <p className="mt-1 text-sm text-mute">
            Mission {current.ambulance.id} · {current.ambulance.statut} · arrivée estimée dans {current.ambulance.etaMinutes} min
          </p>
        </section>
      )}

      {fiche && (
        <section className="border border-line bg-panel p-4 space-y-3">
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <h2 className="font-medium">
              Résumé du dossier — {fiche.patient.prenom} {fiche.patient.nom}
            </h2>
            <span className="text-warn text-sm">Priorité {fiche.priorite}</span>
          </div>
          <p className="text-sm text-mute">{fiche.synthese}</p>
          <p className="text-sm">
            {fiche.patient.pathologie}
            {fiche.constantes &&
              ` · FC ${fiche.constantes.frequenceCardiaque} bpm · SpO₂ ${fiche.constantes.saturation}%`}
            {fiche.constantes?.chuteDetectee && " · Chute détectée"}
          </p>
          <div className="grid gap-3 md:grid-cols-2 text-sm">
            <div>
              <h3 className="text-mute mb-1">Alertes récentes</h3>
              {fiche.alertesRecentes.length === 0 && <p>Aucune alerte récente.</p>}
              {fiche.alertesRecentes.map((alerte) => (
                <div key={alerte.id} className="text-warn">
                  <p>
                    {alerte.type} · {alerte.gravite} - {alerte.message}
                    {alerte.news2Complete && ` · NEWS2 ${alerte.news2Score}/20`}
                  </p>
                  {alerte.news2Complete && alerte.news2Details.length > 0 && (
                    <p className="text-xs text-mute">{alerte.news2Details.join(" · ")}</p>
                  )}
                </div>
              ))}
            </div>
            <div>
              <h3 className="text-mute mb-1">Traitement en cours</h3>
              {fiche.patient.traitements.map((traitement) => (
                <p key={traitement.medicament}>
                  {traitement.medicament} · {traitement.posologie}
                </p>
              ))}
            </div>
          </div>
        </section>
      )}

      <section>
        <h2 className="text-lg font-medium mb-2">Interventions récentes</h2>
        <ul className="text-sm border border-line bg-panel">
          {journal.slice(0, 8).map((entry, index) => (
            <li key={entry.alertId ?? `${entry.ins}-${index}`} className="flex flex-wrap justify-between gap-2 px-4 py-3 border-b border-line last:border-0">
              <span>{formatPatientLabel(entry.ins, patients)} · {entry.workflow}</span>
              <Badge appearance="tint" color={entry.executionStatus === "TERMINE" ? "success" : "warning"}>
                {entry.executionStatus === "TERMINE" ? "Terminée" : entry.executionStatus ?? "À vérifier"}
              </Badge>
            </li>
          ))}
          {journal.length === 0 && (
            <li className="px-4 py-4 text-mute">
              Aucune intervention récente. Sélectionnez un patient et lancez une simulation pour découvrir le parcours.
            </li>
          )}
        </ul>
      </section>
    </div>
  );
}
