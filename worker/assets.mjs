// Puts the files the browser loads into dist/.
import { build } from "esbuild";
import { cpSync, mkdirSync } from "node:fs";
mkdirSync("dist", { recursive: true });
cpSync("public", "dist", { recursive: true });
cpSync("node_modules/htmx.org/dist/htmx.min.js", "dist/htmx.min.js");
cpSync("node_modules/@fontsource-variable/archivo/files/archivo-latin-wght-normal.woff2", "dist/archivo.woff2");
await build({ entryPoints: ["worker/check.mjs"], bundle: true, minify: true, format: "esm", outfile: "dist/check.js", target: "es2020" });
