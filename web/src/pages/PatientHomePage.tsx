import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { Badge, MessageBar, MessageBarBody, Skeleton, SkeletonItem } from "@fluentui/react-components";
import { CalendarBlank, FirstAid, Heartbeat } from "@phosphor-icons/react";
import { getJson, graphql, type Dossier, type Ordonnance, type RendezVous } from "../api";
import { currentPatientId } from "../keycloak";

const PATIENT_QUERY = `
  query($ins: ID!) {
    patient(ins: $ins) {
      ins nom prenom age serviceHospitalier pathologie risque profil
      constantes { horodatage frequenceCardiaque saturation tensionSys tensionDia temperature frequenceRespiratoire chuteDetectee }
      alertes { id type gravite message horodatage news2Score news2Complete news2Details }
      traitements { medicament posologie depuis }
    }
  }
`;

function formatAppointment(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat("fr-FR", {
        dateStyle: "long",
        timeStyle: "short",
      }).format(date);
}

export default function PatientHomePage() {
  const ins = currentPatientId();
  const [patient, setPatient] = useState<Dossier | null>(null);
  const [appointments, setAppointments] = useState<RendezVous[]>([]);
  const [prescriptions, setPrescriptions] = useState<Ordonnance[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!ins) {
      setError("Votre compte n’est associé à aucun dossier patient. Contactez l’équipe de soins.");
      setLoading(false);
      return;
    }

    let active = true;
    Promise.all([
      graphql<{ patient: Dossier | null }>(PATIENT_QUERY, { ins }),
      getJson<RendezVous[]>(`/api/rendez-vous?ins=${encodeURIComponent(ins)}`),
      getJson<Ordonnance[]>(`/api/ordonnances?ins=${encodeURIComponent(ins)}`),
    ])
      .then(([dossier, rdvs, ordonnances]) => {
        if (!active) return;
        setPatient(dossier.patient
          ? {
              ...dossier.patient,
              alertes: [...dossier.patient.alertes].sort(
                (a, b) => Date.parse(b.horodatage) - Date.parse(a.horodatage),
              ),
            }
          : null);
        setAppointments(
          rdvs
            .filter((appointment) => appointment.statut !== "ANNULE" && appointment.statut !== "ANNULEE")
            .sort((a, b) => Date.parse(b.debut) - Date.parse(a.debut)),
        );
        setPrescriptions(
          [...ordonnances].sort((a, b) => Date.parse(b.date) - Date.parse(a.date)),
        );
      })
      .catch((requestError: unknown) => {
        if (active) {
          setError(requestError instanceof Error
            ? requestError.message
            : "Impossible de charger votre espace santé.");
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [ins]);

  const nextAppointment = appointments
    .filter((appointment) => {
      const date = Date.parse(appointment.debut);
      return Number.isNaN(date) || date >= Date.now();
    })
    .sort((a, b) => Date.parse(a.debut) - Date.parse(b.debut))[0];

  return (
    <div className="space-y-7">
      <header className="border-b border-line pb-5">
        <h1 className="text-2xl md:text-3xl font-medium tracking-tight">
          {patient ? `Bonjour ${patient.prenom}` : "Votre espace santé"}
        </h1>
        <p className="mt-2 max-w-[60ch] text-mute">
          Retrouvez ici vos rendez-vous, vos informations de suivi et vos droits de soins.
        </p>
      </header>

      {error && (
        <MessageBar intent="error">
          <MessageBarBody>{error}</MessageBarBody>
        </MessageBar>
      )}

      {loading && (
        <div className="space-y-3" aria-label="Chargement de votre espace">
          <Skeleton>
            <SkeletonItem size={32} />
            <SkeletonItem className="mt-3 h-24" />
          </Skeleton>
        </div>
      )}

      {!loading && !error && !patient && (
        <MessageBar intent="warning">
          <MessageBarBody>
            Aucun dossier de suivi n’a été trouvé pour votre compte. Vous pouvez tout de même gérer vos rendez-vous.
          </MessageBarBody>
        </MessageBar>
      )}

      {!loading && !error && (
        <>
          <section aria-labelledby="next-appointment-heading" className="border-l-4 border-teal bg-panel p-5">
            <div className="flex flex-wrap items-start justify-between gap-4">
              <div>
                <h2 id="next-appointment-heading" className="text-lg font-medium">
                  {nextAppointment ? "Votre prochain rendez-vous" : "Aucun rendez-vous à venir"}
                </h2>
                {nextAppointment ? (
                  <p className="mt-2 text-mute">
                    {formatAppointment(nextAppointment.debut)} avec {nextAppointment.praticien}
                    {nextAppointment.specialite ? ` · ${nextAppointment.specialite}` : ""}
                  </p>
                ) : (
                  <p className="mt-2 max-w-[55ch] text-mute">
                    Consultez les créneaux disponibles et choisissez le moment qui vous convient.
                  </p>
                )}
              </div>
              <Link
                to="/rendez-vous"
                className="inline-flex min-h-11 items-center gap-2 rounded-[4px] bg-teal px-4 py-2 font-medium text-white hover:bg-teal-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
              >
                <CalendarBlank size={18} />
                {nextAppointment ? "Gérer mes rendez-vous" : "Prendre rendez-vous"}
              </Link>
            </div>
          </section>

          <div className="grid gap-5 xl:grid-cols-[1.2fr_0.8fr]">
            <section aria-labelledby="follow-up-heading" className="border border-line bg-panel p-5">
              <div className="flex items-center gap-2">
                <Heartbeat size={20} className="text-teal" />
                <h2 id="follow-up-heading" className="text-lg font-medium">Mon suivi</h2>
              </div>
              {patient ? (
                <>
                  <p className="mt-2 text-mute">{patient.pathologie} · suivi en {patient.serviceHospitalier}</p>
                  {patient.constantes ? (
                    <dl className="mt-5 grid grid-cols-2 gap-4 sm:grid-cols-4">
                      <div>
                        <dt className="text-sm text-mute">Fréquence cardiaque</dt>
                        <dd className="mt-1 text-lg font-medium">{patient.constantes.frequenceCardiaque} bpm</dd>
                      </div>
                      <div>
                        <dt className="text-sm text-mute">Saturation en oxygène</dt>
                        <dd className="mt-1 text-lg font-medium">{patient.constantes.saturation}%</dd>
                      </div>
                      <div>
                        <dt className="text-sm text-mute">Tension artérielle</dt>
                        <dd className="mt-1 text-lg font-medium">
                          {patient.constantes.tensionSys}/{patient.constantes.tensionDia}
                        </dd>
                      </div>
                      <div>
                        <dt className="text-sm text-mute">Température</dt>
                        <dd className="mt-1 text-lg font-medium">{patient.constantes.temperature} °C</dd>
                      </div>
                    </dl>
                  ) : (
                    <p className="mt-4 text-sm text-mute">Aucune mesure récente n’est disponible.</p>
                  )}
                  {patient.alertes.length > 0 && (
                    <div className="mt-5 border-t border-line pt-4">
                      <h3 className="font-medium">Informations récentes</h3>
                      <ul className="mt-2 space-y-3">
                        {patient.alertes.slice(0, 3).map((alert) => (
                          <li key={alert.id} className="flex flex-wrap items-start gap-2 text-sm">
                            <Badge
                              appearance="tint"
                              color={alert.gravite === "CRITIQUE" ? "danger" : alert.gravite === "ELEVE" ? "warning" : "informative"}
                            >
                              {alert.gravite}
                            </Badge>
                            <span>{alert.message}</span>
                          </li>
                        ))}
                      </ul>
                    </div>
                  )}
                  {patient.traitements.length > 0 && (
                    <div className="mt-5 border-t border-line pt-4">
                      <h3 className="font-medium">Traitements enregistrés</h3>
                      <ul className="mt-2 space-y-2 text-sm text-mute">
                        {patient.traitements.map((treatment) => (
                          <li key={treatment.medicament}>{treatment.medicament} · {treatment.posologie}</li>
                        ))}
                      </ul>
                    </div>
                  )}
                  <p className="mt-4 text-xs text-mute">
                    Ces informations sont fournies à titre indicatif. Pour toute question médicale, contactez votre équipe de soins.
                  </p>
                </>
              ) : (
                <p className="mt-3 text-sm text-mute">Votre équipe de soins pourra associer votre dossier à votre compte.</p>
              )}
            </section>

            <section aria-labelledby="prescriptions-heading" className="border border-line bg-panel p-5">
              <div className="flex items-center gap-2">
                <FirstAid size={20} className="text-teal" />
                <h2 id="prescriptions-heading" className="text-lg font-medium">Mes ordonnances</h2>
              </div>
              {prescriptions.length > 0 ? (
                <ul className="mt-4 divide-y divide-line">
                  {prescriptions.map((prescription) => (
                    <li key={prescription.id} className="py-3 first:pt-0">
                      <p className="font-medium">{prescription.date} · {prescription.praticien}</p>
                      <p className="mt-1 text-sm text-mute">{prescription.medicaments.join(", ")}</p>
                      <p className="mt-1 text-xs text-mute">
                        {prescription.renouvelable === "true" ? "Renouvelable" : "Non renouvelable"}
                      </p>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="mt-3 text-sm text-mute">
                  Aucune ordonnance enregistrée pour le moment.
                </p>
              )}
              <Link
                to="/assurance"
                className="mt-5 inline-flex min-h-11 items-center font-medium text-teal-ink underline underline-offset-4 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2"
              >
                Consulter mes droits et remboursements
              </Link>
            </section>
          </div>
        </>
      )}
    </div>
  );
}
