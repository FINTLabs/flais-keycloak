import "./App.css";
import novariLogo from "./assets/novari-logo.png";
import Keycloak from "keycloak-js";
import { memo, useState, type FC } from "react";
import ClaimsViewer from "./components/claimsViewer";

interface IAppProps {
  keycloak: Keycloak;
}

const App: FC<IAppProps> = ({ keycloak }) => {
  const [authenticated, setAuthenticated] = useState(!!keycloak.authenticated);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const claims = keycloak.tokenParsed;
  const name =
    claims?.name || claims?.preferred_username || "Authenticated user";

  const handleLogout = async (frontchannel: boolean) => {
    setBusy(true);
    setError("");
    try {
      if (frontchannel) {
        await keycloak.logout({
          redirectUri: new URL(import.meta.env.BASE_URL, window.location.origin)
            .href,
        });
        return;
      }

      if (!keycloak.refreshToken || !keycloak.clientId) {
        throw new Error("Missing session credentials");
      }
      const endpoint = new URL(keycloak.createLogoutUrl());
      endpoint.search = "";
      const response = await fetch(endpoint, {
        method: "POST",
        credentials: "omit",
        redirect: "error",
        body: new URLSearchParams({
          client_id: keycloak.clientId,
          refresh_token: keycloak.refreshToken,
        }),
      });
      if (!response.ok) throw new Error("Keycloak logout failed");
      keycloak.clearToken();
      setAuthenticated(false);
    } catch {
      setError("Unable to sign out. Please try again.");
    } finally {
      setBusy(false);
    }
  };

  const handleLogin = async () => {
    setBusy(true);
    setError("");
    try {
      await keycloak.login();
    } catch {
      setError("Unable to open sign in. Please try again.");
      setBusy(false);
    }
  };

  return (
    <div className="app-shell">
      <header className="navbar">
        <a
          className="brand"
          href={window.location.pathname}
          aria-label="Flais demo home"
        >
          <img className="brand-logo" src={novariLogo} alt="Novari IKS" />
          <span>
            FLAIS <span className="brand-subtitle">/ Identity demo</span>
          </span>
        </a>
        <span className="environment">Keycloak</span>
      </header>
      <main>
        <div className="page-heading">
          <div>
            <p className="eyebrow">IDENTITY EXPLORER</p>
            <h1>Your session</h1>
          </div>
          <span className={`status ${authenticated ? "status-active" : ""}`}>
            <span aria-hidden="true" />
            {authenticated ? "Authenticated" : "Signed out"}
          </span>
        </div>
        {error && (
          <p className="error-message" role="alert">
            {error}
          </p>
        )}
        {authenticated ? (
          <>
            <section className="session-card" aria-label="Current session">
              <div className="identity">
                <div className="avatar" aria-hidden="true">
                  {String(name).slice(0, 1).toUpperCase()}
                </div>
                <div>
                  <p className="eyebrow">SIGNED IN AS</p>
                  <h2>{name}</h2>
                  <p className="muted">
                    {claims?.email ||
                      claims?.preferred_username ||
                      "Keycloak session"}
                  </p>
                </div>
              </div>
              <div className="logout-actions">
                <button
                  className="button button-secondary"
                  disabled={busy}
                  onClick={() => handleLogout(false)}
                >
                  Backchannel logout
                </button>
                <button
                  className="button"
                  disabled={busy}
                  onClick={() => handleLogout(true)}
                >
                  Frontchannel logout
                </button>
              </div>
            </section>
            <div className="session-details">
              <div>
                <span>Realm</span>
                <strong>{keycloak.realm}</strong>
              </div>
              <div>
                <span>Application</span>
                <strong>{keycloak.clientId}</strong>
              </div>
              <div>
                <span>Authentication</span>
                <strong>OpenID Connect</strong>
              </div>
            </div>
            <ClaimsViewer keycloak={keycloak} />
          </>
        ) : (
          <section className="signed-out">
            <span className="signed-out-icon" aria-hidden="true">
              ↗
            </span>
            <h2>Ready when you are.</h2>
            <p>Sign in to explore your session and token claims.</p>
            <button className="button" disabled={busy} onClick={handleLogin}>
              {busy ? "Opening sign in…" : "Sign in with Keycloak"}
            </button>
          </section>
        )}
      </main>
      <footer>
        <span>FLAIS · Identity demo</span>
      </footer>
    </div>
  );
};

export default memo(App);
