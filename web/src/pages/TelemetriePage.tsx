import { useEffect, useState } from "react";
import { Badge, MessageBar, MessageBarBody, Skeleton, SkeletonItem } from "@fluentui/react-components";
import { Link } from "react-router-dom";
import { formatPatientLabel, getJson, type Patient } from "../api";

type Vital = {
  ins: string;
  deviceId: string;
  timestampMs: number;
  heartRate: number;
  spo2: number;
  systolic: number;
  diastolic: number;
  temperature: number;
  respiratoryRate: number;
  fallDetected: boolean;
  supplementalOxygen: boolean;
  alteredMentalStatus: boolean;
  news2Score: number;
  news2Complete: boolean;
  news2Details: string[];
};

type Alert = {
  id: string;
  ins: string;
  type: string;
  severity: string;
  message: string;
  timestampMs: number;
  news2Score: number;
  news2Complete: boolean;
  news2Details: string[];
};

export default function TelemetriePage() {
  const [vitals, setVitals] = useState<Record<string, Vital>>({});
  const [alerts, setAlerts] = useState<Alert[]>([]);
  const [patients, setPatients] = useState<Patient[]>([]);
  const [patientDirectoryUnavailable, setPatientDirectoryUnavailable] = useState(false);
  const [error, setError] = useState("");
  const [updatedAt, setUpdatedAt] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    getJson<Patient[]>("/api/patients")
      .then((directory) => {
        if (active) setPatients(directory);
      })
      .catch(() => {
        if (active) setPatientDirectoryUnavailable(true);
      });
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    let active = true;
    let inFlight = false;
    const tick = async () => {
      if (inFlight) return;
      inFlight = true;
      try {
        const [v, a] = await Promise.all([
          getJson<Record<string, Vital>>("/api/telemetrie/vitals"),
          getJson<Alert[]>("/api/telemetrie/alertes"),
        ]);
        if (active) {
          setVitals(v);
          setAlerts([...a].sort((left, right) => right.timestampMs - left.timestampMs));
          setUpdatedAt(Date.now());
          setError("");
        }
      } catch (e) {
        if (active) setError(String((e as Error).message));
      } finally {
        inFlight = false;
        if (active) setLoading(false);
      }
    };
    tick();
    const id = setInterval(tick, 2000);
    return () => {
      active = false;
      clearInterval(id);
    };
  }, []);

  const rows = Object.values(vitals).sort((left, right) => right.timestampMs - left.timestampMs);

  return (
    <div className="space-y-6">
      <header className="border-b border-line pb-5">
        <h1 className="text-2xl md:text-3xl font-medium tracking-tight">Mesures et alertes</h1>
        <p className="mt-2 max-w-[65ch] text-mute">
          Les mesures des capteurs se mettent à jour automatiquement toutes les deux secondes.
          Une alerte signale une valeur nécessitant votre attention.
        </p>
      </header>
      {patientDirectoryUnavailable && (
        <MessageBar intent="warning">
          <MessageBarBody>Les noms des patients sont indisponibles ; les identifiants restent affichés.</MessageBarBody>
        </MessageBar>
      )}
      {updatedAt && (
        <p role="status" className="text-sm text-mute">
          Dernière actualisation : {new Date(updatedAt).toLocaleTimeString("fr-FR")}
        </p>
      )}
      <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
        {rows.map((v) => (
          <article key={v.ins} className="border border-line bg-panel p-4">
            <div className="font-mono text-xs text-mute">{v.deviceId}</div>
            <div className="mt-1 font-medium">{formatPatientLabel(v.ins, patients)}</div>
            <dl className="mt-3 grid grid-cols-2 gap-y-1 text-sm font-mono">
              <dt className="text-mute">FC</dt>
              <dd className={v.heartRate > 130 ? "text-warn" : ""}>{v.heartRate} bpm</dd>
              <dt className="text-mute">SpO2</dt>
              <dd className={v.spo2 < 90 ? "text-warn" : ""}>{v.spo2}%</dd>
              <dt className="text-mute">PA</dt>
              <dd>
                {v.systolic}/{v.diastolic}
              </dd>
              <dt className="text-mute">FR</dt>
              <dd>{v.respiratoryRate}</dd>
              <dt className="text-mute">Chute</dt>
              <dd className={v.fallDetected ? "text-warn" : ""}>
                {v.fallDetected ? "Détectée" : "Non détectée"}
              </dd>
              <dt className="text-mute">NEWS2</dt>
              <dd>
                {v.news2Complete ? (
                  <Badge
                    appearance="tint"
                    color={v.news2Score >= 7 ? "danger" : v.news2Score >= 5 ? "warning" : "success"}
                  >
                    {v.news2Score}/20
                  </Badge>
                ) : (
                  <Badge appearance="outline" color="subtle">
                    Données incomplètes
                  </Badge>
                )}
              </dd>
            </dl>
            {v.news2Complete && (
              <div className="mt-3 space-y-1">
                <p className="text-xs text-mute">
                  Aide de démonstration, non destinée à la décision clinique.
                </p>
                {v.news2Details.some((detail) => !detail.endsWith(": 0")) && (
                  <p className="text-xs">
                    {v.news2Details.filter((detail) => !detail.endsWith(": 0")).join(" · ")}
                  </p>
                )}
              </div>
            )}
          </article>
        ))}
      </div>
      {loading && rows.length === 0 && (
        <div className="grid gap-3 md:grid-cols-3" aria-label="Chargement des mesures">
          {Array.from({ length: 3 }, (_, index) => (
            <Skeleton key={index} className="border border-line bg-panel p-4">
              <SkeletonItem />
              <SkeletonItem className="mt-3" />
              <SkeletonItem className="mt-3" />
            </Skeleton>
          ))}
        </div>
      )}
      {rows.length === 0 && !error && !loading && (
        <p className="border border-line bg-panel px-4 py-5 text-sm text-mute">
          Aucune mesure reçue. Vérifiez que le simulateur de capteurs est démarré, puis attendez quelques secondes.
        </p>
      )}

      <section>
        <div className="mb-2 flex flex-wrap items-baseline justify-between gap-2">
          <h2 className="font-medium">Alertes gRPC</h2>
        </div>
        {error && (
          <MessageBar intent="error" className="mb-3">
            <MessageBarBody>
              Impossible d&apos;actualiser la télémétrie : {error}. Vérifiez les services et le simulateur IoT.
            </MessageBarBody>
          </MessageBar>
        )}
        <ul className="border border-line bg-panel">
          {alerts.slice(0, 12).map((a) => (
            <li key={a.id} className="px-3 py-2 text-sm border-b border-line last:border-0">
              <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                <Badge appearance="tint" color={a.severity === "CRITIQUE" ? "danger" : "warning"}>
                  {a.type}
                </Badge>
                <span className="text-xs text-mute">{formatPatientLabel(a.ins, patients)}</span>
                <span>{a.message}</span>
                {a.news2Complete && (
                  <span className="font-mono text-xs">NEWS2 {a.news2Score}/20</span>
                )}
                <Link
                  to={`/orchestration?ins=${encodeURIComponent(a.ins)}`}
                  className="ml-auto min-h-11 inline-flex items-center font-medium text-teal-ink underline underline-offset-4 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
                >
                  Voir la prise en charge
                </Link>
              </div>
            </li>
          ))}
          {alerts.length === 0 && <li className="px-3 py-3 text-sm text-mute">Aucune alerte pour l&apos;instant.</li>}
        </ul>
      </section>
    </div>
  );
}
