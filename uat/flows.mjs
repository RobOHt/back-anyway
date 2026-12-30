// Walks every main flow on a running site.  node uat/flows.mjs <url> [desktop|phone]   ENGINE=webkit|chromium  LIVE=1 also asks the model
import { createRequire } from "node:module";
import assert from "node:assert/strict";
const require = createRequire(process.env.PLAYWRIGHT_FROM ?? import.meta.url);
const pw = require("playwright-core");
const [url = "http://localhost:8933", size = "desktop"] = process.argv.slice(2);
const engine = process.env.ENGINE ?? "chromium", phone = size === "phone", tag = `${engine}-${size}`;
const browser = await pw[engine].launch(process.env.BROWSER_PATH ? { executablePath: process.env.BROWSER_PATH } : {});
const context = await browser.newContext(phone ? { viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true, deviceScaleFactor: 2 } : { viewport: { width: 1280, height: 860 } });
const page = await context.newPage(), errors = [];
page.on("console", (m) => m.type() === "error" && errors.push(m.text()));
page.on("pageerror", (e) => errors.push(String(e)));
const press = (l) => (phone ? l.tap() : l.click());
const shot = (n, full = false) => process.env.SHOTS && page.screenshot({ path: `docs/uat/${tag}-${n}.png`, fullPage: full });
const fits = async (n) => assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `${n} scrolls sideways`);
const step = async (name, f) => { await f(); console.log(`ok ${tag} ${name}`); };
const chosen = (n) => page.locator("#count").filter({ hasText: `${n} of 5` }).waitFor();

await step("home shows the first evening", async () => {
  await page.goto(url, { waitUntil: "networkidle" });
  assert.match(await page.locator("h1").innerText(), /worth/);
  assert.ok((await page.locator("[name=pick]").count()) > 10);
  assert.equal(await page.locator(".spark").first().isVisible(), true);
  await fits("home"); await shot("home");
});
await step("a sixth item cannot be ticked", async () => {
  for (let i = 0; i < 5; i++) await press(page.locator("[name=pick]").nth(i));
  await chosen(5);
  assert.equal(await page.locator("[name=pick]:not(:checked):not(:disabled)").count(), 0);
});
await step("sorting keeps the ticks", async () => {
  await press(page.getByRole("link", { name: "Worth a request" }));
  await page.locator(".seg [aria-current]", { hasText: "Worth" }).waitFor();
  assert.equal(await page.locator("[name=pick]:checked").count(), 5); await chosen(5);
});
await step("sending shows what each request did, and the link holds it", async () => {
  await press(page.getByRole("button", { name: "Send and see tomorrow" }));
  await page.locator(".result").waitFor();
  assert.equal(await page.locator(".result ul:not(.tally) li").count(), 5);
  await page.waitForURL(/p=\d+(-\d+){4}/); await fits("result"); await shot("result");
  await page.waitForTimeout(150); // let htmx settle
  const before = await page.locator("#week").innerText();
  await page.reload({ waitUntil: "networkidle" });
  assert.equal(await page.locator("#week").innerText(), before);
});
await step("back returns to the evening before", async () => {
  await page.goBack(); await page.waitForFunction(() => !document.querySelector(".result"));
  await page.goForward(); await page.locator(".result").waitFor();
});
await step("the week can be finished", async () => {
  for (let n = 1; n < 7; n++) {
    const now = await page.locator(".nights .now").innerText();
    if (n % 2) await press(page.locator("[name=pick]").first());
    await press(page.getByRole("button", { name: "Send and see tomorrow" }));
    await page.waitForFunction((d) => document.querySelector(".nights .now")?.innerText !== d, now);
  }
  await page.getByRole("heading", { name: "The week is over" }).waitFor();
  assert.equal(await page.locator(".bar").count(), 5); await fits("end"); await shot("end", true);
  await press(page.getByRole("link", { name: "Play the week again" }));
  await page.locator("[name=pick]").first().waitFor();
});
if (process.env.LIVE) for (const [name, label] of [["from the list", "plain list"], ["with return history", "return history"]])
  await step(`the model picks ${name}`, async () => {
    await press(page.getByRole("button", { name }));
    await page.locator(".advice").filter({ hasText: label }).waitFor({ timeout: 60000 });
    assert.equal(await page.locator(".advice li").count(), 5); await chosen(5); await fits("advice"); await shot(name.replaceAll(" ", "-"));
  });
await step("evidence", async () => {
  await press(page.getByRole("link", { name: "Evidence" }).first()); await page.getByRole("heading", { name: "Evidence" }).waitFor();
  assert.ok((await page.locator(".bar").count()) >= 14);
  const over = await page.locator(".fill,.ci").evaluateAll((l) => l.filter((e) => e.getBoundingClientRect().right > e.parentElement.getBoundingClientRect().right + 1).length);
  assert.equal(over, 0, "a bar leaves its track"); await fits("evidence"); await shot("evidence", true);
});
await step("your data: sample, arrival time, a bad file", async () => {
  await press(page.getByRole("link", { name: "Your data" }).first()); await page.locator("html[data-ready]").waitFor();
  await press(page.getByRole("button", { name: "Try the sample file" }));
  await page.locator(".report").waitFor();
  const worth = () => page.locator("td.worth").first().innerText(), first = await worth();
  await page.selectOption("#arrives", "3"); await page.waitForFunction((w) => document.querySelector("td.worth") && document.querySelector("td.worth").innerText !== w, first);
  assert.ok(Number(await worth()) < Number(first)); await fits("report"); await shot("your-data", true);
  await page.setInputFiles("#file", { name: "x.csv", mimeType: "text/csv", buffer: Buffer.from("a,b\n1,<img src=x onerror=alert(1)>") });
  await page.locator("[role=alert]").filter({ hasText: "Missing column" }).waitFor();
});
await step("works without JavaScript", async () => {
  const c = await browser.newContext({ javaScriptEnabled: false }), p = await c.newPage();
  await p.goto(url); await p.locator("[name=pick]").first().check(); await p.getByRole("button", { name: "Send and see tomorrow" }).click();
  assert.equal(await p.locator(".result ul:not(.tally) li").count(), 1); await c.close();
});
assert.deepEqual(errors, []);
await browser.close();
console.log(`${tag}: every flow passed`);
