import { mountApp } from "./app";

const root = document.querySelector<HTMLDivElement>("#app");
if (root) void mountApp(root);
