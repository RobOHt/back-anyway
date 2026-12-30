// Cloudflare's side: routing, the free model and its daily limit. Everything else is Kotlin.
import { DurableObject } from "cloudflare:workers";
import { Site } from "./build/compileSync/js/main/productionExecutable/kotlin/back-anyway-worker.mjs";
import week from "../data/week.json";
import results from "../study/results.json";
import agents from "../study/agents.json";
import css from "./site.css";

const MODEL = "@cf/thinkingmachines/inkling-2-small";
const DAILY_NEURONS = 2500;
const SYSTEM = `You plan replenishment for a grocery chain. Every evening you get the list of items that were sold out all day. You can send five urgent requests to the distribution centre. A request brings the item back on the shelf tomorrow. The stores also have their normal deliveries, which you do not see.
Pick the five requests that will add the most sales. For each, estimate the extra units it will sell over the next 7 days compared with not sending it.
Answer with JSON only: {"requests":[{"row":1,"extra_units":1.0,"why":"one short sentence"}]} with exactly five different rows.`;

const site = new Site(JSON.stringify(week), JSON.stringify(results), JSON.stringify(agents), css);
const html = (body, status = 200, extra = {}) =>
  new Response(body, { status, headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", Vary: "HX-Request", "X-Content-Type-Options": "nosniff", "Referrer-Policy": "strict-origin-when-cross-origin", ...extra } });

export class Meter extends DurableObject {
  async used(day) { return (await this.ctx.storage.get(day)) ?? 0; }
  async add(day, n) { await this.ctx.storage.put(day, ((await this.ctx.storage.get(day)) ?? 0) + n); }
}

async function assist(request, env, url) {
  let form;
  try { form = await request.formData(); } catch { return new Response("Send the form fields p and sort.", { status: 400 }); }
  const p = String(form.get("p") ?? ""), sort = String(form.get("sort") ?? "");
  const history = url.searchParams.get("mode") === "history";
  const say = (m) => html(site.problem(p, m, sort));
  const prompt = site.prompt(p, history);
  if (!prompt) return html(site.get("/week", p, null, [], sort, true));
  const { success } = await env.LIMITER.limit({ key: request.headers.get("cf-connecting-ip") ?? "none" });
  if (!success) return say("That was a lot of requests in one minute. Give it a moment.");
  const meter = env.METER.get(env.METER.idFromName("all"));
  const day = new Date().toISOString().slice(0, 10);
  if ((await meter.used(day)) >= DAILY_NEURONS) return say("The free model time for today is used up. It comes back at midnight UTC. You can still pick by hand.");
  try {
    const r = await Promise.race([
      env.AI.run(MODEL, { messages: [{ role: "system", content: SYSTEM }, { role: "user", content: prompt }], reasoning_effort: "low", max_tokens: 3000 }),
      new Promise((_, no) => setTimeout(() => no(new Error("timeout")), 40000)),
    ]);
    await meter.add(day, r.usage?.neurons ?? 150);
    return html(site.proposal(p, r.choices?.[0]?.message?.content ?? r.response ?? "", history, sort));
  } catch (e) {
    console.error("model", e?.message);
    await meter.add(day, 150);
    return say("The model did not answer in time. Try again, or pick by hand.");
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url), q = url.searchParams;
    if (url.pathname === "/assist") return request.method === "POST" ? assist(request, env, url) : Response.redirect(new URL("/", url), 303);
    if (request.method !== "GET" && request.method !== "HEAD") return new Response("Not allowed", { status: 405 });
    const fragment = request.headers.get("HX-Request") === "true" && request.headers.get("HX-History-Restore-Request") !== "true";
    const p = q.get("p") ?? "", picks = q.getAll("pick"), sort = q.get("sort");
    const night = q.has("night") ? Number.parseInt(q.get("night"), 10) : null;
    const next = night === null ? null : site.after(p, night, picks, sort);
    // Without JavaScript the form is a plain page load, so send it on to the clean link.
    if (next && !fragment) return Response.redirect(new URL(next, url), 303);
    const body = site.get(url.pathname.replace(/(.)\/+$/, "$1"), p, night, picks, sort, fragment);
    return body === null || body === undefined ? html(site.notFound(), 404) : html(body, 200, next ? { "HX-Push-Url": next } : {});
  },
};
