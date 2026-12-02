import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, userEvent } from "storybook/test";
import { createKcPageStory } from "../KcPageStory";

const { KcPageStory } = createKcPageStory({
  pageId: "login-page-expired.ftl",
});

const meta = {
  title: "login/login-page-expired.ftl",
  component: KcPageStory,
  args: {
    kcContext: {
      url: {
        loginRestartFlowUrl: "#restart-login",
        loginAction: "#continue-login",
      },
    },
  },
} satisfies Meta<typeof KcPageStory>;

export default meta;

type Story = StoryObj<typeof meta>;

export const Default: Story = {
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("heading", { name: "Page has expired" }),
    ).toBeVisible();
    const restart = canvas.getByRole("link", { name: "Restart sign-in" });
    const continueLogin = canvas.getByRole("link", {
      name: "Continue sign-in",
    });
    await expect(restart).toHaveAttribute("href", "#restart-login");
    await expect(continueLogin).toHaveAttribute("href", "#continue-login");
    await userEvent.tab();
    await expect(restart).toHaveFocus();
    await userEvent.tab();
    await expect(continueLogin).toHaveFocus();
  },
};

export const Norwegian: Story = {
  args: {
    kcContext: {
      ...meta.args.kcContext,
      locale: { currentLanguageTag: "no" },
    },
  },
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("heading", { name: "Siden er utløpt" }),
    ).toBeVisible();
    await expect(
      canvas.getByRole("link", { name: "Start innloggingen på nytt" }),
    ).toBeVisible();
    await expect(
      canvas.getByRole("link", { name: "Fortsett innloggingen" }),
    ).toBeVisible();
  },
};
