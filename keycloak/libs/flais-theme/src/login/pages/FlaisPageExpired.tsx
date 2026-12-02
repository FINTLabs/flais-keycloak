import React from "react";
import "../components/SubmitButton.css";

import type { KcContext } from "../KcContext";
import type { I18n } from "../i18n";
import { LoginCard } from "../components/LoginCard";
import { LoginHeader } from "../components/LoginHeader";
import { PageWrapper } from "../components/PageWrapper";

export interface FlaisPageExpiredProps {
  kcContext: Extract<KcContext, { pageId: "login-page-expired.ftl" }>;
  i18n: I18n;
}

const FlaisPageExpiredComponent = ({
  kcContext,
  i18n,
}: FlaisPageExpiredProps) => {
  const { url } = kcContext;

  return (
    <PageWrapper>
      <LoginCard>
        <LoginHeader
          title={i18n.msgStr("pageExpiredTitle")}
          subtitle={i18n.msgStr("pageExpiredSubtitle")}
        />

        <div id="kc-page-expired" className="space-y-3 pt-3">
          <a
            id="loginRestartLink"
            href={url.loginRestartFlowUrl}
            className="login-action w-full"
          >
            {i18n.msgStr("pageExpiredRestart")}
          </a>
          <a
            id="loginContinueLink"
            href={url.loginAction}
            className="inline-flex min-h-11 w-full items-center justify-center rounded-md text-sm text-accent underline underline-offset-4 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-focus focus-visible:ring-offset-2 focus-visible:ring-offset-focus-offset"
          >
            {i18n.msgStr("pageExpiredContinue")}
          </a>
        </div>
      </LoginCard>
    </PageWrapper>
  );
};

export const FlaisPageExpired = React.memo(FlaisPageExpiredComponent);
