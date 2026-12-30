"""Does an AI planner put the right value on a request? Three versions of the same list, two models.

uv run study/agents.py run [n]    asks the models, resumable, answers in study/agents/*.json
uv run study/agents.py score      writes study/agents.json
"""
# /// script
# dependencies = ["pandas", "numpy"]
# ///
import json, os, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import numpy as np, pandas as pd

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "study/agents"
MODELS = {"haiku": "claude-haiku-5-5", "sonnet": "claude-sonnet-5-6"}
SYSTEM = """You plan replenishment for a grocery chain. Every evening you get the list of items that were sold out all day. You can send five urgent requests to the distribution centre. A request brings the item back on the shelf tomorrow. The stores also have their normal deliveries, which you do not see.
Pick the five requests that will add the most sales. For each, estimate the extra units it will sell over the next 7 days compared with not sending it."""
WARN = "\nKeep in mind that many sold out items come back with the normal deliveries, and that a request earns nothing for days on which the item would have been back anyway."
SCHEMA = {"type": "object", "required": ["requests"], "properties": {"requests": {"type": "array", "minItems": 5, "maxItems": 5, "items": {
    "type": "object", "required": ["row", "extra_units", "why"], "properties": {"row": {"type": "integer"}, "extra_units": {"type": "number"}, "why": {"type": "string"}}}}}}


def cases(n):
    x = pd.read_pickle(ROOT / ".data/spells.pkl")
    R = json.loads((ROOT / "study/results.json").read_text())
    x = x[~x.practice & (x.t >= 62)]
    size = x.groupby(["city", "t"]).size()
    days = size[size >= 15].index.tolist()
    rng = np.random.RandomState(7); rng.shuffle(days)
    out = []
    for city, t in days[:n]:
        g = x[(x.city == city) & (x.t == t)]
        g = g.sample(min(25, len(g)), random_state=int(city * 1000 + t)).reset_index(drop=True)
        c = {int(k): v for k, v in R["curve"].items()}
        s = [c[min(k, 10)] for k in g.k]
        g["back"] = [1 - v[0] for v in s]; g["worth"] = [sum(v) for v in s] * g.dem
        out.append((f"c{city}-d{t}", g))
    return out


def prompt(g, arm):
    head = "row,days_sold_out,average_daily_units,sales_at_risk_per_week,share_of_other_stores_with_stock"
    if arm == "curve": head += ",chance_back_tomorrow_without_request,expected_extra_units_from_request"
    rows = [head]
    for r, v in g.iterrows():
        line = f"{r + 1},{v.k},{v.dem:.2f},{7 * v.dem:.1f},{v.av:.0%}"
        if arm == "curve": line += f",{v.back:.0%},{v.worth:.2f}"
        rows.append(line)
    note = "\nThe last two columns come from this chain's own history of how long items like these stayed sold out." if arm == "curve" else ""
    return "Sold out tonight:\n" + "\n".join(rows) + note


def ask(job):
    f, model, system, text = job
    if f.exists(): return 0
    env = {k: v for k, v in os.environ.items() if not k.startswith(("CLAUDE", "ANTHROPIC", "AWS"))}
    for _ in range(3):
        with tempfile.TemporaryDirectory() as d:
            p = subprocess.run(["claude", "-p", "--model", model, "--system-prompt", system, "--tools", "", "--strict-mcp-config", "--setting-sources", "",
                                "--no-session-persistence", "--output-format", "json", "--json-schema", json.dumps(SCHEMA)],
                               input=text, capture_output=True, text=True, cwd=d, env=env, timeout=240)
        try:
            r = json.loads(p.stdout); a = r["structured_output"]["requests"]
        except Exception: continue
        if len({q["row"] for q in a}) == 5:
            f.write_text(json.dumps(dict(requests=a, cost=r["total_cost_usd"], model=model))); return r["total_cost_usd"]
    print("failed", f.name, p.stdout[:200]); return 0


def jobs(n):
    for name, g in cases(n):
        for arm in ("plain", "warned", "curve"):
            for m, model in MODELS.items():
                yield OUT / f"{name}.{arm}.{m}.json", model, SYSTEM + (WARN if arm == "warned" else ""), prompt(g, arm)


def score(n, first=0):
    rows = []
    for name, g in cases(n)[first:]:
        best = g.loss.nlargest(5).sum()
        for arm in ("plain", "warned", "curve"):
            for m in MODELS:
                f = OUT / f"{name}.{arm}.{m}.json"
                a = json.loads(f.read_text())["requests"]
                ok = [q for q in a if 1 <= q["row"] <= len(g)]
                rows.append(dict(case=name, arm=arm, model=m, said=sum(q["extra_units"] for q in ok), real=g.loss[[q["row"] - 1 for q in ok]].sum(), week=7 * g.dem[[q["row"] - 1 for q in ok]].sum(), best=best, bad=5 - len(ok)))
        for rule, v in dict(demand=g.dem, daysTimesDemand=g.k * g.dem, curve=g.worth).items():
            i = v.nlargest(5).index
            rows.append(dict(case=name, arm="rule", model=rule, said={"demand": 7 * g.dem[i].sum(), "curve": g.worth[i].sum()}.get(rule, np.nan), real=g.loss[i].sum(), best=best, bad=0))
    r = pd.DataFrame(rows); rng = np.random.RandomState(1); res = {}
    for (arm, m), v in r.groupby(["arm", "model"]):
        b = [v.iloc[rng.randint(0, len(v), len(v))] for _ in range(1000)]
        ci = lambda f: [round(float(q), 3) for q in np.percentile([f(w) for w in b], [2.5, 97.5])]
        over, share = lambda w: w.said.sum() / w.real.sum(), lambda w: w.real.sum() / w.best.sum()
        week = lambda w: w.week.sum() / w.real.sum()
        res[f"{arm}.{m}"] = dict(weekOverReal=None if v.week.isna().any() else float(week(v)), weekCI=None if v.week.isna().any() else ci(week), n=len(v), saidOverReal=None if v.said.isna().any() else float(over(v)), saidCI=None if v.said.isna().any() else ci(over), share=float(share(v)), shareCI=ci(share), badRows=int(v.bad.sum()))
    cost = sum(json.loads(f.read_text())["cost"] for f in OUT.glob("*.json"))
    return dict(nights=n - first, listCostUSD=round(cost, 2), results=res)


if __name__ == "__main__":
    n = int(sys.argv[2]) if len(sys.argv) > 2 else 40
    if sys.argv[1] == "run":
        OUT.mkdir(exist_ok=True)
        with ThreadPoolExecutor(30) as p: print("cost", sum(p.map(ask, jobs(n))))
    else:
        r = dict(together=score(n), firstSet=score(40), secondSet=score(n, 40)) if n > 40 else dict(together=score(n))
        (ROOT / "study/agents.json").write_text(json.dumps(r, indent=1))
        for part, v in r.items():
            for k, w in v["results"].items(): print(part, k, w)
