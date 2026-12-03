import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router-dom";
import { FluentProvider, webLightTheme } from "@fluentui/react-components";
import App from "./App";
import { keycloak } from "./keycloak";
import "./index.css";

const atlasTheme = {
  ...webLightTheme,
  colorBrandForeground1: "#0a4f4b",
  colorBrandForeground2: "#0f7a74",
  colorBrandBackground: "#0f7a74",
  colorBrandBackgroundHover: "#0a4f4b",
  colorBrandBackgroundPressed: "#083e3a",
  borderRadiusMedium: "4px",
};

const root = createRoot(document.getElementById("root")!);

keycloak
  .init({ onLoad: "login-required", pkceMethod: "S256", checkLoginIframe: false })
  .then((authenticated) => {
    if (!authenticated) {
      throw new Error("Authentification Keycloak requise.");
    }
    root.render(
      <StrictMode>
        <FluentProvider theme={atlasTheme}>
          <BrowserRouter>
            <App />
          </BrowserRouter>
        </FluentProvider>
      </StrictMode>
    );
  })
  .catch((error: unknown) => {
    root.render(
      <main role="alert" className="p-8 text-red-800">
        Connexion impossible. Vérifiez que Keycloak est démarré, puis rechargez la page.
        <pre className="mt-3 whitespace-pre-wrap text-sm">{String(error)}</pre>
      </main>
    );
  });
