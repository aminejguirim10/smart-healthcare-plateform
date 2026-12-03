import { lazy, Suspense } from "react";
import { NavLink, Route, Routes } from "react-router-dom";
import { Button, Skeleton, SkeletonItem } from "@fluentui/react-components";
import {
  Ambulance,
  CalendarBlank,
  Gear,
  FirstAid,
  Graph,
  Heartbeat,
  Stethoscope,
  UserCircle,
} from "@phosphor-icons/react";
import { currentUserRole, currentUsername, keycloak } from "./keycloak";

const Dashboard = lazy(() => import("./pages/Dashboard"));
const PatientHomePage = lazy(() => import("./pages/PatientHomePage"));
const RendezVousPage = lazy(() => import("./pages/RendezVousPage"));
const AssurancePage = lazy(() => import("./pages/AssurancePage"));
const TelemetriePage = lazy(() => import("./pages/TelemetriePage"));
const OrchestrationPage = lazy(() => import("./pages/OrchestrationPage"));
const AdminPage = lazy(() => import("./pages/AdminPage"));

const clinicianLinks = [
  { to: "/", label: "Patients à suivre", icon: Graph },
  { to: "/telemetrie", label: "Mesures et alertes", icon: Heartbeat },
  { to: "/orchestration", label: "Prise en charge", icon: Ambulance },
  { to: "/rendez-vous", label: "Rendez-vous", icon: CalendarBlank },
  { to: "/assurance", label: "Droits et soins", icon: FirstAid },
];

const patientLinks = [
  { to: "/", label: "Mon espace santé", icon: UserCircle },
  { to: "/rendez-vous", label: "Mes rendez-vous", icon: CalendarBlank },
  { to: "/assurance", label: "Mes droits et soins", icon: FirstAid },
];

const adminLinks = [
  { to: "/admin", label: "Administration", icon: Gear },
];

export default function App() {
  const role = currentUserRole();
  const isClinician = role === "clinician";
  const isPatient = role === "patient";
  const isAdmin = role === "admin";
  const links = isClinician
    ? clinicianLinks
    : isPatient
      ? patientLinks
      : isAdmin
        ? adminLinks
        : [];

  return (
    <div className="min-h-[100dvh] grid grid-cols-1 lg:grid-cols-[240px_1fr]">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:bg-panel focus:px-3 focus:py-2 focus:text-ink"
      >
        Aller au contenu principal
      </a>
      <aside className="bg-ink text-paper px-4 py-4 flex flex-col gap-4 lg:fixed lg:inset-y-0 lg:left-0 lg:z-20 lg:h-dvh lg:w-60 lg:gap-8 lg:overflow-y-auto lg:px-5 lg:py-6">
        <div>
          <div className="flex items-center gap-2 text-teal">
            <Stethoscope size={22} weight="bold" />
            <span className="font-medium tracking-tight">CHU Atlas</span>
          </div>
          <p className="mt-2 text-sm text-paper/70 leading-snug">
            {isClinician
              ? "Suivi clinique et coordination"
              : isAdmin
                ? "Administration de la plateforme"
                : isPatient
                  ? "Vos rendez-vous et votre suivi"
                  : "Espace santé"}
          </p>
        </div>
        <nav aria-label="Navigation principale" className="flex flex-wrap gap-1 lg:flex-col lg:flex-nowrap">
          {links.map((l) => (
            <NavLink
              key={l.to}
              to={l.to}
              end={l.to === "/"}
              className={({ isActive }) =>
                `flex shrink-0 items-center gap-2 px-3 py-2 text-sm rounded-[4px] whitespace-nowrap ${
                  isActive ? "bg-teal text-paper" : "text-paper/80 hover:bg-white/5"
                }`
              }
            >
              <l.icon size={18} />
              {l.label}
            </NavLink>
          ))}
        </nav>
        <div className="mt-auto flex flex-col gap-2 text-xs text-paper/70">
          <div className="flex items-center gap-2">
            <UserCircle size={18} />
            <span>{currentUsername()}</span>
          </div>
          {role !== "unknown" && (
            <span className="pl-6 text-paper/60">
              {isClinician ? "Espace professionnel" : isAdmin ? "Espace administrateur" : "Espace patient"}
            </span>
          )}
          {role === "unknown" && (
            <p role="alert" className="text-sm text-red-200">
              Votre compte n’a pas de rôle patient, clinicien ou administrateur. Contactez l’administrateur.
            </p>
          )}
          <Button
            appearance="secondary"
            size="small"
            onClick={() => void keycloak.logout({ redirectUri: window.location.origin })}
          >
            Se déconnecter
          </Button>
        </div>
      </aside>
      <main id="main-content" className="min-w-0 px-4 py-5 md:px-8 md:py-7 max-w-[1400px] w-full lg:col-start-2">
        <Suspense
          fallback={
            <div className="space-y-4" aria-label="Chargement de la page">
              <Skeleton>
                <SkeletonItem size={32} />
                <SkeletonItem className="mt-3" />
                <SkeletonItem className="mt-6 h-56" />
              </Skeleton>
            </div>
          }
        >
          <Routes>
            <Route
              path="/"
              element={
                role === "patient" ? (
                  <PatientHomePage />
                ) : role === "clinician" ? (
                  <Dashboard />
                ) : role === "admin" ? (
                  <AdminPage />
                ) : (
                  <p role="alert">Accès indisponible pour ce compte.</p>
                )
              }
            />
            <Route
              path="/rendez-vous"
              element={isPatient || isClinician ? <RendezVousPage /> : <p role="alert">Cette page est réservée aux patients et à l’équipe clinique.</p>}
            />
            <Route
              path="/assurance"
              element={isPatient || isClinician ? <AssurancePage /> : <p role="alert">Cette page est réservée aux patients et à l’équipe clinique.</p>}
            />
            <Route
              path="/admin"
              element={isAdmin ? <AdminPage /> : <p role="alert">Cette page est réservée aux administrateurs.</p>}
            />
            <Route
              path="/telemetrie"
              element={isClinician ? <TelemetriePage /> : <p role="alert">Cette page est réservée à l’équipe clinique.</p>}
            />
            <Route
              path="/orchestration"
              element={isClinician ? <OrchestrationPage /> : <p role="alert">Cette page est réservée à l’équipe clinique.</p>}
            />
          </Routes>
        </Suspense>
      </main>
    </div>
  );
}
