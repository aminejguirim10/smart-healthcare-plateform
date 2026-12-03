import { useEffect, useState } from "react";
import {
  Button,
  Dropdown,
  Input,
  MessageBar,
  MessageBarBody,
  Option,
} from "@fluentui/react-components";
import { CalendarX, PencilSimple } from "@phosphor-icons/react";
import { formatPatientLabel, getJson, sendJson, type Creneau, type Patient, type RendezVous } from "../api";
import { currentPatientId, currentUserRole } from "../keycloak";
import Modal from "../components/Modal";

export default function RendezVousPage() {
  const isPatient = currentUserRole() === "patient";
  const ownPatientId = currentPatientId();
  const [patients, setPatients] = useState<Patient[]>([]);
  const [ins, setIns] = useState(ownPatientId ?? "");
  const [creneaux, setCreneaux] = useState<Creneau[]>([]);
  const [rdvs, setRdvs] = useState<RendezVous[]>([]);
  const [motif, setMotif] = useState("");
  const [creneauId, setCreneauId] = useState("");
  const [editing, setEditing] = useState<RendezVous | null>(null);
  const [confirmingCancellation, setConfirmingCancellation] = useState<RendezVous | null>(null);
  const [cancelBusy, setCancelBusy] = useState(false);
  const [editCreneauId, setEditCreneauId] = useState("");
  const [editMotif, setEditMotif] = useState("");
  const [error, setError] = useState("");
  const [phone, setPhone] = useState("");
  const [email, setEmail] = useState("");
  const [address, setAddress] = useState("");
  const [city, setCity] = useState("");
  const [success, setSuccess] = useState("");

  const load = async (current = ins) => {
    setError("");
    try {
      const [p, c] = await Promise.all([
        getJson<Patient[]>("/api/patients"),
        getJson<Creneau[]>("/api/creneaux"),
      ]);
      setPatients(p);
      setCreneaux(c);
      const selectedIns = isPatient
        ? ownPatientId
        : p.some((patient) => patient.ins === current)
          ? current
          : p[0]?.ins ?? "";
      if (!selectedIns) {
        setRdvs([]);
        setError(isPatient
          ? "Aucun dossier patient n’est associé à ce compte."
          : "Aucun patient n’est accessible à ce compte.");
        return;
      }
      if (selectedIns !== current) {
        setIns(selectedIns);
        return;
      }
      const r = await getJson<RendezVous[]>(`/api/rendez-vous?ins=${encodeURIComponent(selectedIns)}`);
      setRdvs(r);
      const me = p.find((x) => x.ins === selectedIns);
      if (me) {
        setPhone(me.telephone);
        setEmail(me.email);
        setAddress(me.adresse);
        setCity(me.ville);
      }
    } catch (e) {
      setError(String((e as Error).message));
    }
  };

  useEffect(() => {
    load(ins);
  }, [ins]);

  async function book() {
    setError("");
    setSuccess("");
    try {
      await sendJson("/api/rendez-vous", "POST", { ins, creneauId, motif });
      setCreneauId("");
      setMotif("");
      setSuccess("Votre rendez-vous est confirmé.");
      await load();
    } catch (e) {
      setError(String((e as Error).message));
    }
  }

  async function updateAppointment() {
    if (!editing) return;
    setError("");
    setSuccess("");
    try {
      await sendJson(`/api/rendez-vous/${editing.id}`, "PUT", {
        creneauId: editCreneauId,
        motif: editMotif,
      });
      setEditing(null);
      setSuccess("Votre rendez-vous a été modifié.");
      await load(ins);
    } catch (e) {
      setError(String((e as Error).message));
    }
  }

  async function cancel(id: string) {
    if (cancelBusy) return;
    setCancelBusy(true);
    setError("");
    setSuccess("");
    try {
      await sendJson(`/api/rendez-vous/${id}`, "DELETE");
      setConfirmingCancellation(null);
      setSuccess("Votre rendez-vous a été annulé.");
      await load(ins);
    } catch (e) {
      setConfirmingCancellation(null);
      setError(String((e as Error).message));
    } finally {
      setCancelBusy(false);
    }
  }

  async function saveProfil() {
    setError("");
    setSuccess("");
    try {
      await sendJson(`/api/patients/${ins}`, "PATCH", {
        telephone: phone,
        email,
        adresse: address,
        ville: city,
      });
      setSuccess("Vos coordonnées ont été enregistrées.");
      await load(ins);
    } catch (e) {
      setError(String((e as Error).message));
    }
  }

  return (
    <div className="space-y-6">
      <header className="border-b border-line pb-5">
        <h1 className="text-2xl md:text-3xl font-medium tracking-tight">
          {isPatient ? "Mes rendez-vous" : "Rendez-vous des patients"}
        </h1>
        <p className="text-mute mt-2 max-w-[65ch]">
          {isPatient
            ? "Choisissez un créneau disponible, puis retrouvez ou modifiez vos rendez-vous ci-dessous."
            : "Sélectionnez un patient pour consulter ses rendez-vous et coordonner les créneaux."}
        </p>
      </header>

      {error && (
        <MessageBar intent="error">
          <MessageBarBody>Action non terminée. {error}</MessageBarBody>
        </MessageBar>
      )}

      {success && (
        <MessageBar intent="success">
          <MessageBarBody>{success}</MessageBarBody>
        </MessageBar>
      )}

      {!isPatient && (
        <label className="flex flex-col gap-1 text-sm max-w-md">
          Patient concerné
          <Dropdown
            value={patients.some((patient) => patient.ins === ins)
              ? formatPatientLabel(ins, patients)
              : "Choisir un patient"}
            selectedOptions={ins ? [ins] : []}
            onOptionSelect={(_, data) => {
              setEditing(null);
              setIns(data.optionValue ?? "");
            }}
            aria-label="Choisir le patient à consulter"
          >
            {patients.map((p) => (
              <Option key={p.ins} value={p.ins} text={formatPatientLabel(p.ins, patients)}>
                {formatPatientLabel(p.ins, patients)}
              </Option>
            ))}
          </Dropdown>
        </label>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <section className="border border-line bg-panel p-5 space-y-4">
          <div>
            <h2 className="text-lg font-medium">{isPatient ? "Réserver un créneau" : "Planifier un rendez-vous"}</h2>
            <p className="mt-1 text-sm text-mute">
              {isPatient
                ? "Choisissez une date, puis indiquez la raison de votre consultation."
                : "Choisissez un créneau disponible et indiquez le motif de consultation."}
            </p>
          </div>
          <label className="flex flex-col gap-1 text-sm">
            Date et praticien
            <Dropdown
              value={creneaux.find((slot) => slot.id === creneauId)
                ? `${new Date(creneaux.find((slot) => slot.id === creneauId)!.debut).toLocaleString("fr-FR")} · ${creneaux.find((slot) => slot.id === creneauId)!.specialite}`
                : "Choisir un créneau"}
              selectedOptions={creneauId ? [creneauId] : []}
              onOptionSelect={(_, data) => setCreneauId(data.optionValue ?? "")}
              aria-label="Choisir la date et le praticien"
            >
              {creneaux
                .filter((c) => c.disponible)
                .map((c) => (
                  <Option
                    key={c.id}
                    value={c.id}
                    text={`${new Date(c.debut).toLocaleString("fr-FR")} · ${c.specialite} · ${c.praticien}`}
                  >
                    {new Date(c.debut).toLocaleString("fr-FR")} · {c.specialite} · {c.praticien}
                  </Option>
                ))}
            </Dropdown>
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Raison de la consultation
            <Input
              value={motif}
              onChange={(_, data) => setMotif(data.value)}
              placeholder="Ex. suivi annuel"
              aria-label="Raison de la consultation"
            />
          </label>
          <Button
            appearance="primary"
            onClick={book}
            disabled={!creneauId || !motif.trim() || !ins}
          >
            Réserver ce créneau
          </Button>
        </section>

        {isPatient && <section className="border border-line bg-panel p-5 space-y-3">
          <div>
            <h2 className="text-lg font-medium">Mes coordonnées</h2>
            <p className="mt-1 text-sm text-mute">Gardez vos informations de contact à jour.</p>
          </div>
          <label className="flex flex-col gap-1 text-sm">
            Téléphone
            <Input
              value={phone}
              onChange={(_, data) => setPhone(data.value)}
              aria-label="Téléphone"
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            E-mail
            <Input
              value={email}
              onChange={(_, data) => setEmail(data.value)}
              type="email"
              aria-label="E-mail"
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Adresse
            <Input
              value={address}
              onChange={(_, data) => setAddress(data.value)}
              aria-label="Adresse"
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Ville
            <Input
              value={city}
              onChange={(_, data) => setCity(data.value)}
              aria-label="Ville"
            />
          </label>
          <Button
            appearance="outline"
            onClick={saveProfil}
          >
            Enregistrer mes coordonnées
          </Button>
        </section>}
      </div>

      <section aria-labelledby="appointments-list-heading" className="border border-line bg-panel overflow-x-auto">
        <div className="border-b border-line px-4 py-3">
          <h2 id="appointments-list-heading" className="text-lg font-medium">Rendez-vous enregistrés</h2>
        </div>
        <table className="w-full text-sm">
          <thead className="text-left text-mute">
            <tr className="border-b border-line">
              <th className="px-3 py-2 font-medium">Quand</th>
              <th className="px-3 py-2 font-medium">Praticien</th>
              <th className="px-3 py-2 font-medium">Motif</th>
              <th className="px-3 py-2 font-medium"></th>
            </tr>
          </thead>
          <tbody>
            {rdvs.map((r) => (
              <tr key={r.id} className="border-b border-line last:border-0">
                <td className="px-3 py-2 font-mono">{r.debut}</td>
                <td className="px-3 py-2">{r.praticien}</td>
                <td className="px-3 py-2">{r.motif}</td>
                <td className="px-3 py-2">
                  <div className="flex flex-wrap gap-2">
                    <Button
                      appearance="outline"
                      size="small"
                      icon={<PencilSimple size={16} />}
                      style={{ color: "var(--color-teal)", borderColor: "var(--color-teal)" }}
                      onClick={() => {
                        setEditing(r);
                        setEditCreneauId(r.creneauId);
                        setEditMotif(r.motif);
                      }}
                    >
                      Modifier
                    </Button>
                    <Button
                      appearance="outline"
                      size="small"
                      icon={<CalendarX size={16} />}
                      style={{ color: "var(--color-warn)", borderColor: "var(--color-warn)" }}
                      onClick={() => setConfirmingCancellation(r)}
                    >
                      Annuler
                    </Button>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {rdvs.length === 0 && (
          <p className="px-4 py-5 text-sm text-mute">
            {isPatient
              ? "Vous n’avez pas encore de rendez-vous. Choisissez un créneau dans le formulaire ci-dessus."
              : "Aucun rendez-vous pour ce patient. Vous pouvez en planifier un avec le formulaire ci-dessus."}
          </p>
        )}
      </section>
      <Modal
        open={!!editing}
        onOpenChange={(open) => { if (!open) setEditing(null); }}
        title="Modifier votre rendez-vous"
      >
        <div className="space-y-4">
          <label className="flex flex-col gap-1 text-sm">
            Créneau
            <Dropdown
              value={
                creneaux.find((c) => c.id === editCreneauId)
                  ? `${new Date(creneaux.find((c) => c.id === editCreneauId)!.debut).toLocaleString("fr-FR")} · ${creneaux.find((c) => c.id === editCreneauId)!.specialite}`
                  : editCreneauId || "Choisir un créneau"
              }
              selectedOptions={editCreneauId ? [editCreneauId] : []}
              onOptionSelect={(_, data) => setEditCreneauId(data.optionValue ?? "")}
              aria-label="Choisir un nouveau créneau"
            >
              {creneaux
                .filter((c) => c.disponible || c.id === editing?.creneauId)
                .map((c) => (
                  <Option
                    key={c.id}
                    value={c.id}
                    text={`${new Date(c.debut).toLocaleString("fr-FR")} · ${c.specialite} · ${c.praticien}`}
                  >
                    {new Date(c.debut).toLocaleString("fr-FR")} · {c.specialite} · {c.praticien}
                  </Option>
                ))}
            </Dropdown>
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Motif
            <Input
              value={editMotif}
              onChange={(_, data) => setEditMotif(data.value)}
              aria-label="Motif modifié"
            />
          </label>
          <div className="flex justify-end gap-2 pt-2">
            <Button appearance="outline" onClick={() => setEditing(null)}>
              Annuler
            </Button>
            <Button appearance="primary" onClick={updateAppointment}>
              Enregistrer
            </Button>
          </div>
        </div>
      </Modal>
      <Modal
        open={!!confirmingCancellation}
        onOpenChange={(open) => {
          if (!open && !cancelBusy) setConfirmingCancellation(null);
        }}
        title="Confirmer l’annulation"
        maxWidth="480px"
      >
        {confirmingCancellation && (
          <div className="space-y-5">
            <div className="flex items-start gap-3">
              <span className="rounded-full bg-warn/10 p-2 text-warn">
                <CalendarX size={20} aria-hidden="true" />
              </span>
              <div className="space-y-1">
                <p className="font-medium">Annuler ce rendez-vous ?</p>
                <p className="text-sm text-mute">
                  {new Date(confirmingCancellation.debut).toLocaleString("fr-FR")} · {confirmingCancellation.praticien}
                </p>
                <p className="text-sm text-mute">Cette action libérera le créneau réservé.</p>
              </div>
            </div>
            <div className="flex flex-wrap justify-end gap-2">
              <Button
                appearance="outline"
                onClick={() => setConfirmingCancellation(null)}
                disabled={cancelBusy}
              >
                Garder le rendez-vous
              </Button>
              <Button
                appearance="primary"
                icon={<CalendarX size={17} />}
                style={{ backgroundColor: "var(--color-warn)", color: "white" }}
                onClick={() => void cancel(confirmingCancellation.id)}
                disabled={cancelBusy}
              >
                {cancelBusy ? "Annulation…" : "Confirmer l’annulation"}
              </Button>
            </div>
          </div>
        )}
      </Modal>
    </div>
  );
}
