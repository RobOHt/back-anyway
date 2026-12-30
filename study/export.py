"""Writes the data the site plays back and the fixture the Kotlin tests check against.

uv run study/export.py
"""
# /// script
# dependencies = ["duckdb", "pandas", "numpy", "scikit-learn"]
# ///
import json, sys
from pathlib import Path
import numpy as np, pandas as pd
sys.path.insert(0, str(Path(__file__).parent))
from study import ROOT, WARM, curve, load, practice, spells, worth

START, NIGHTS, STORES = 77, 7, 20
z = load(); x = pd.read_pickle(ROOT / ".data/spells.pkl"); R = json.loads((ROOT / "study/results.json").read_text())
out = z["H"] >= 16

# The week: the city with the most stores, its first 20 test stores by number, the week that starts on day 77.
st = pd.DataFrame(dict(s=z["s"], city=z["city"])).drop_duplicates()
city = st.city.value_counts().index[0]
stores = [s for s in sorted(st[st.city == city].s) if not practice(s)][:STORES]
w = x[x.s.isin(stores) & (x.t >= START) & (x.t < START + NIGHTS)]
nights = []
for t in range(START, START + NIGHTS):
    g = w[w.t == t].sort_values(["s", "i"])
    nights.append([dict(id=int(v.i), store=stores.index(v.s) + 1, item=int(z["p"][v.i]), out=int(v.k), demand=round(float(v.dem), 3), after=round(float(v.aft), 3),
                        elsewhere=round(float(v.av), 3), others=int(v.others), stays=int(v.rem), past=[round(float(q), 1) for q in z["Q"][v.i, t - WARM + 1 : t + 1]],
                        gone="".join("1" if o else "0" for o in out[v.i, t - WARM + 1 : t + 1])) for v in g.itertuples()])
res = ROOT / "worker/src/jsMain/resources"; res.mkdir(parents=True, exist_ok=True)
(ROOT / "data").mkdir(exist_ok=True)
(ROOT / "data/week.json").write_text(json.dumps(dict(firstDate=str(z["days"][START])[:10], city=int(city), nights=nights), separators=(",", ":")))
print("city", city, "nights", [len(n) for n in nights])

# Fixture: 400 items picked at random, with the curve and the worth Python gets from them alone
i = np.sort(np.random.RandomState(5).choice(len(out), 400, replace=False))
sub = {k: (v[i] if k in ("Q", "H", "s", "p", "city", "c1") else v) for k, v in z.items()}
f = spells(sub); c = curve(f)
f["worth"] = worth(c, f.k, f.dem); f["worth2"] = worth(c, f.k, f.dem, 2)
fx = ROOT / "engine/src/jvmTest/resources"; fx.mkdir(parents=True, exist_ok=True)
(fx / "python.json").write_text(json.dumps(dict(
    items=[dict(units=[round(float(q), 3) for q in sub["Q"][j]], out="".join("1" if o else "0" for o in sub["H"][j] >= 16)) for j in range(400)],
    curve=c, detections=f[["i", "t", "k", "rem", "dem", "worth", "worth2"]].values.tolist()), separators=(",", ":")))
# Sample file for "your data": the first 5 test stores of the second largest city, 40 items each at most
city2 = st.city.value_counts().index[1]
s2 = [s for s in sorted(st[st.city == city2].s) if not practice(s)][:5]
rows = ["store,item,date,units,sold_out"]
for j in np.where(np.isin(z["s"], s2))[0]:
    rows += [f"{z['s'][j]},{z['p'][j]},{str(z['days'][t])[:10]},{z['Q'][j, t]:.1f},{int(out[j, t])}" for t in range(z["Q"].shape[1])]
pub = ROOT / "public"; pub.mkdir(exist_ok=True)
(pub / "sample.csv").write_text("\n".join(rows) + "\n"); print("sample rows", len(rows))
