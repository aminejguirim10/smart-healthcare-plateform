import { useEffect, useState } from "react";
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
import { Link } from "react-router-dom";
import { graphql, type Dossier } from "../api";

const QUERY = `
  query($service: String, $pathologie: String, $risque: NiveauRisque) {
    patients(service: $service, pathologie: $pathologie, risque: $risque) {
      ins nom prenom age serviceHospitalier pathologie risque profil
      constantes { frequenceCardiaque saturation tensionSys tensionDia chuteDetectee }
      alertes { id type gravite message horodatage news2Score news2Complete news2Details }
      traitements { medicament posologie }
    }
  }
`;

const HISTORIQUE_QUERY = `
  query($ins: ID!) {
    patient(ins: $ins) {
      ins
      historiqueSoins
    }
  }
`;

const risques = ["", "FAIBLE", "MODERE", "ELEVE", "CRITIQUE"];



export default function Dashboard() {
  const [service, setService] = useState("");
  const [pathologie, setPathologie] = useState("");
  const [risque, setRisque] = useState("");
  const [rows, setRows] = useState<Dossier[]>([]);
  const [error, setError] = useState("");
  const [selected, setSelected] = useState<Dossier | null>(null);
  const [historique, setHistorique] = useState<string[]>([]);
  const [historiqueError, setHistoriqueError] = useState("");
  const [histLoading, setHistLoading] = useState(false);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError("");
    graphql<{ patients: Dossier[] }>(QUERY, {
      ...(service ? { service } : {}),
      ...(pathologie ? { pathologie } : {}),
      ...(risque ? { risque } : {}),
    })
      .then((d) => {
        if (active) {
          const patients = d.patients.map((patient) => ({
            ...patient,
            alertes: [...patient.alertes].sort(
              (left, right) => Date.parse(right.horodatage) - Date.parse(left.horodatage),
            ),
          }));
          setRows(patients);
          setSelected((current) =>
            current && patients.some((patient) => patient.ins === current.ins)
              ? patients.find((patient) => patient.ins === current.ins) ?? null
              : patients[0] ?? null,
          );
        }
      })
      .catch((e) => {
        if (active) setError(String(e.message));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [service, pathologie, risque]);

  useEffect(() => {
    if (!selected) {
      setHistorique([]);
      setHistoriqueError("");
      return;
    }
    let active = true;
    setHistLoading(true);
    setHistoriqueError("");
    graphql<{ patient: { historiqueSoins: string[] } | null }>(HISTORIQUE_QUERY, { ins: selected.ins })
      .then((d) => {
        if (active) setHistorique(d.patient?.historiqueSoins ?? []);
      })
      .catch((historyLoadError: unknown) => {
        if (active) {
          setHistoriqueError(historyLoadError instanceof Error
            ? historyLoadError.message
            : "Impossible de charger l’historique.");
        }
      })
      .finally(() => {
        if (active) setHistLoading(false);
      });
    return () => {
      active = false;
    };
  }, [selected?.ins]);

  return (
    <div className="space-y-6">
      <header className="border-b border-line pb-5">
        <h1 className="text-2xl md:text-3xl font-medium tracking-tight">Patients à suivre</h1>
        <p className="mt-2 max-w-[65ch] text-mute">
          Choisissez un patient pour consulter son état et ses alertes. Si une intervention est nécessaire,
          ouvrez ensuite la prise en charge.
        </p>
      </header>

      <section aria-label="Filtres de recherche" className="border border-line bg-panel p-4">
        <h2 className="font-medium">Affiner la liste</h2>
        <div className="mt-3 grid grid-cols-1 md:grid-cols-3 gap-3">
        <label className="flex flex-col gap-1 text-sm">
          Service hospitalier
          <Input
            value={service}
            onChange={(_, data) => setService(data.value)}
            placeholder="Ex. cardiologie"
            aria-label="Filtrer par service"
          />
        </label>
        <label className="flex flex-col gap-1 text-sm">
          Pathologie
          <Input
            value={pathologie}
            onChange={(_, data) => setPathologie(data.value)}
            placeholder="Ex. insuffisance cardiaque"
            aria-label="Filtrer par pathologie"
          />
        </label>
        <label className="flex flex-col gap-1 text-sm">
          Priorité de suivi
          <Dropdown
            value={risque}
            selectedOptions={risque ? [risque] : []}
            onOptionSelect={(_, data) => setRisque(data.optionValue ?? "")}
            aria-label="Filtrer par niveau de risque"
          >
            {risques.map((r) => (
              <Option key={r || "tous"} value={r} text={r || "Tous"}>
                {r || "Tous"}
              </Option>
            ))}
          </Dropdown>
        </label>
        </div>
      </section>

      {error && (
        <MessageBar intent="error">
          <MessageBarBody>Impossible de charger la cohorte : {error}</MessageBarBody>
        </MessageBar>
      )}

      <div className="grid grid-cols-1 xl:grid-cols-[1.4fr_1fr] gap-6">
        <section aria-labelledby="patient-list-heading" className="overflow-x-auto border border-line bg-panel">
          <div className="border-b border-line px-4 py-3">
            <h2 id="patient-list-heading" className="text-lg font-medium">Liste des patients</h2>
            {!loading && <p className="mt-1 text-sm text-mute">{rows.length} dossier(s) accessible(s)</p>}
          </div>
          <table className="w-full text-sm">
            <thead className="text-left text-mute">
              <tr className="border-b border-line">
                <th className="px-3 py-2 font-medium">Patient</th>
                <th className="px-3 py-2 font-medium">Service</th>
                <th className="px-3 py-2 font-medium">FC / SpO2</th>
                <th className="px-3 py-2 font-medium">Risque</th>
              </tr>
            </thead>
            <tbody>
              {loading &&
                Array.from({ length: 4 }, (_, index) => (
                  <tr key={`loading-${index}`} className="border-b border-line">
                    <td colSpan={4} className="px-3 py-3">
                      <Skeleton aria-label="Chargement des dossiers">
                        <SkeletonItem />
                      </Skeleton>
                    </td>
                  </tr>
                ))}
              {rows.map((p) => (
                <tr
                  key={p.ins}
                  className={`border-b border-line last:border-0 hover:bg-paper ${
                    selected?.ins === p.ins ? "bg-paper" : ""
                  }`}
                >
                  <td className="px-3 py-2">
                    <Button
                      appearance="subtle"
                      size="small"
                      className="!px-0 font-medium"
                      onClick={() => setSelected(p)}
                      aria-label={`Ouvrir la fiche de ${p.prenom} ${p.nom}`}
                    >
                      {p.prenom} {p.nom}
                    </Button>
                    <div className="font-mono text-xs text-mute">{p.ins}</div>
                  </td>
                  <td className="px-3 py-2">{p.serviceHospitalier}</td>
                  <td className="px-3 py-2 font-mono">
                    {p.constantes
                      ? `${p.constantes.frequenceCardiaque} / ${p.constantes.saturation}%`
                      : "-"}
                  </td>
                  <td className="px-3 py-2">
                    <Badge
                      appearance="tint"
                      color={p.risque === "CRITIQUE" ? "danger" : p.risque === "ELEVE" ? "warning" : "success"}
                    >
                      {p.risque}
                    </Badge>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {rows.length === 0 && !error && !loading && (
            <div className="px-4 py-6 text-sm text-mute">
              <p>Aucun dossier ne correspond aux filtres.</p>
              {(service || pathologie || risque) && (
                <Button
                  className="mt-3"
                  appearance="outline"
                  onClick={() => {
                    setService("");
                    setPathologie("");
                    setRisque("");
                  }}
                >
                  Effacer les filtres
                </Button>
              )}
            </div>
          )}
        </section>

        <aside aria-label="Dossier du patient sélectionné" className="border border-line bg-panel p-5 min-h-[240px]">
          {selected ? (
            <div className="space-y-3 text-sm">
              <h2 className="text-xl font-medium">
                {selected.prenom} {selected.nom}
              </h2>
              <p className="text-mute">{selected.profil}</p>
              <p>
                {selected.pathologie} · {selected.age} ans
              </p>
              {selected.alertes[0]?.news2Complete && (
                <div className="border-l-2 border-teal pl-3">
                  <div className="flex items-center gap-2">
                    <span className="font-medium">NEWS2 {selected.alertes[0].news2Score}/20</span>
                    <Badge appearance="tint" color={selected.alertes[0].news2Score >= 7 ? "danger" : "warning"}>
                      {selected.alertes[0].news2Score >= 7 ? "Critique" : "Évaluation élevée"}
                    </Badge>
                  </div>
                  <p className="mt-1 text-xs text-mute">
                    Aide de démonstration, ne remplace pas l&apos;évaluation clinique.
                  </p>
                  {selected.alertes[0].news2Details.length > 0 && (
                    <p className="mt-1 text-xs">{selected.alertes[0].news2Details.join(" · ")}</p>
                  )}
                </div>
              )}
              {selected.constantes?.chuteDetectee && (
                <p className="text-warn font-medium">Signal de chute détecté</p>
              )}
              <div>
                <div className="text-mute mb-1">Traitement</div>
                <ul>
                  {selected.traitements.map((t) => (
                    <li key={t.medicament}>
                      {t.medicament} {t.posologie}
                    </li>
                  ))}
                </ul>
              </div>
              <div>
                <div className="text-mute mb-1">Alertes</div>
                {selected.alertes.length === 0 && <p>Aucune alerte récente.</p>}
                {selected.alertes.map((a) => (
                  <p key={a.id} className="text-warn">
                    {a.type}: {a.message}
                  </p>
                ))}
              </div>
              <div>
                <div className="text-mute mb-1">Historique des soins</div>
                {histLoading && <p className="text-mute">Chargement...</p>}
                {!histLoading && historiqueError && (
                  <p role="alert" className="text-warn">Historique indisponible : {historiqueError}</p>
                )}
                {!histLoading && !historiqueError && historique.length === 0 && <p>Aucun antécédent enregistré.</p>}
                {!histLoading && !historiqueError && historique.length > 0 && (
                  <ul className="list-disc pl-4 space-y-0.5">
                    {historique.map((item) => (
                      <li key={item}>{item}</li>
                    ))}
                  </ul>
                )}
              </div>
              <Link
                to={`/orchestration?ins=${encodeURIComponent(selected.ins)}`}
                className="inline-flex min-h-11 items-center rounded-[4px] bg-teal px-4 py-2 font-medium text-white hover:bg-teal-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
              >
                Ouvrir la prise en charge de ce patient
              </Link>
            </div>
          ) : (
            <div>
              <h2 className="text-lg font-medium">Choisir un patient</h2>
              <p className="mt-2 text-sm text-mute">
                Sélectionnez un nom dans la liste pour afficher le résumé et les prochaines actions possibles.
              </p>
            </div>
          )}
        </aside>
      </div>
    </div>
  );
}
