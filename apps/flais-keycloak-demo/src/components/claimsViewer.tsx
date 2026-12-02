import { memo, useState, type FC } from "react";
import { allExpanded, darkStyles, JsonView } from "react-json-view-lite";
import "react-json-view-lite/dist/index.css";
import Keycloak from "keycloak-js";

interface IClaimsViewerProps {
  keycloak: Keycloak;
}

const ClaimsViewer: FC<IClaimsViewerProps> = ({ keycloak }) => {
  const claims = keycloak.tokenParsed || {};
  const [copyStatus, setCopyStatus] = useState("");
  const copyClaims = async () => {
    try {
      await navigator.clipboard.writeText(JSON.stringify(claims, null, 2));
      setCopyStatus("Claims copied");
    } catch {
      setCopyStatus("Unable to copy claims");
    }
  };
  return (
    <section className="claims-card" aria-labelledby="claims-title">
      <div className="claims-heading">
        <div>
          <h2 id="claims-title">
            Token claims{" "}
            <span className="count">{Object.keys(claims).length}</span>
          </h2>
          <p className="muted">
            The access token payload for your current session.
          </p>
        </div>
        <div className="copy-action">
          <span role="status">{copyStatus}</span>
          <button className="button button-secondary" onClick={copyClaims}>
            Copy JSON
          </button>
        </div>
      </div>
      <div className="code-toolbar">
        <span>ACCESS TOKEN</span>
        <span>JSON</span>
      </div>
      <div className="claims-json">
        <JsonView
          data={claims}
          shouldExpandNode={allExpanded}
          style={darkStyles}
        />
      </div>
    </section>
  );
};

export default memo(ClaimsViewer);
