"""Builds study/results.json from FreshRetailNet-50K. See PROTOCOL.md.

uv run study/study.py            (about 40 seconds)
"""
# /// script
# dependencies = ["duckdb", "pandas", "numpy", "scikit-learn"]
# ///
import hashlib, json, sys
from pathlib import Path
import duckdb, numpy as np, pandas as pd

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / ".data"
HORIZON, CUT, WARM, KMAX = 7, 62, 28, 10


def load():
    cube = DATA / "cube2.npz"
    if not cube.exists():
        d = duckdb.sql(f"""select store_id s, product_id p, city_id city, first_category_id c1,
            sale_amount q, stock_hour6_22_cnt h, dt
            from (select * from '{DATA}/train.parquet' union all select * from '{DATA}/eval.parquet')
            order by s, p, dt""").df()
        n = d.dt.nunique()
        assert len(d) % n == 0 and (d.groupby(["s", "p"]).size() == n).all()
        m = d.iloc[::n]
        np.savez(cube, Q=d.q.values.reshape(-1, n), H=d.h.values.reshape(-1, n), s=m.s, p=m.p, city=m.city, c1=m.c1,
                 days=np.array(d.dt.iloc[:n].tolist(), dtype="U10"))
    return dict(np.load(cube))


def practice(store):
    return int(hashlib.md5(str(store).encode()).hexdigest(), 16) % 2 == 0


def spells(z, hours=16):
    Q, H = z["Q"], z["H"]
    out = H >= hours
    n = Q.shape[1]
    g, _ = pd.factorize(pd.Series(z["city"]).astype(str) + "_" + pd.Series(z["p"]).astype(str))
    have = np.zeros((g.max() + 1, n)); size = np.zeros(g.max() + 1)
    np.add.at(have, g, (~out).astype(float)); np.add.at(size, g, 1)
    rows = []
    for t in range(WARM, n - HORIZON):
        i = np.where(out[:, t])[0]
        back = out[i, : t + 1][:, ::-1]
        k = np.where(back.all(1), t + 1, (~back).argmax(1))
        nxt = ~out[i, t + 1 : t + 1 + HORIZON]
        rem = np.where(nxt.any(1), nxt.argmax(1), HORIZON)
        w = ~out[i, t - WARM : t]
        dem = (Q[i, t - WARM : t] * w).sum(1) / np.maximum(w.sum(1), 1)
        a = ~out[i, t + 1 : t + 15]
        aft = (Q[i, t + 1 : t + 15] * a).sum(1) / np.maximum(a.sum(1), 1)
        others = np.maximum(size[g[i]] - 1, 1)
        rows.append(pd.DataFrame(dict(i=i, t=t, k=k, rem=rem, dem=dem, aft=np.where(a.any(1), aft, dem),
                                      others=size[g[i]] - 1, av=have[g[i], t] / others,
                                      s=z["s"][i], city=z["city"][i], c1=z["c1"][i])))
    x = pd.concat(rows, ignore_index=True)
    x = x[x.dem > 0].reset_index(drop=True)
    x["loss"] = x.rem * (x.dem + x.aft) / 2
    prac = {s: practice(s) for s in np.unique(x.s)}
    x["practice"] = x.s.map(prac)
    return x


def curve(x):
    """P(still out on day j | out for k days so far), j = 1..HORIZON"""
    kk = x.k.clip(upper=KMAX)
    return {int(k): [float((v >= j).mean()) for j in range(1, HORIZON + 1)] for k, v in x.rem.groupby(kk)}


def worth(c, k, dem, lead=1):
    days = {kk: sum(v[lead - 1 :]) for kk, v in c.items()}
    return k.clip(upper=KMAX).map(days).values * dem


def boot(stores, fn, reps=1000, seed=1):
    """fn(weights per row) for whole-store resamples"""
    codes, u = pd.factorize(stores)
    rng = np.random.RandomState(seed)
    v = [fn(np.bincount(rng.randint(0, len(u), len(u)), minlength=len(u))[codes]) for _ in range(reps)]
    return [float(np.percentile(v, 2.5)), float(np.percentile(v, 97.5))]


def main():
    z = load(); x = spells(z); R = {}
    out = z["H"] >= 16
    R["data"] = dict(items=len(z["Q"]), stores=int(len(np.unique(z["s"]))), days=int(z["Q"].shape[1]), detections=len(x),
                     soldOutShare=float(out.mean()), firstDay=str(z["days"][0])[:10])
    new = x[x.k == 1]
    R["all"] = dict(new=len(new), backTomorrow=float((new.rem == 0).mean()), backIn3=float((new.rem <= 2).mean()),
                    backTomorrowCI=boot(new.s, lambda w: ((new.rem.values == 0) * w).sum() / w.sum()),
                    byDaysOut={int(k): dict(n=len(v), back=float((v.rem == 0).mean()), mean=float(v.rem.mean()))
                               for k, v in x.groupby(x.k.clip(upper=KMAX))})
    tr, te = x[x.practice & (x.t < CUT)], x[~x.practice & (x.t >= CUT)].copy()
    c = curve(tr); R["curve"] = c
    R["curveTest"] = curve(te)
    te["worth"] = worth(c, te.k, te.dem); te["week"] = 7 * te.dem
    nt = te[te.k == 1]
    L, W, V = te.loss.values, te.week.values, te.worth.values
    R["value"] = dict(n=len(te), week=float(W.sum() / L.sum()), weekCI=boot(te.s, lambda w: (W * w).sum() / (L * w).sum()),
                      curve=float(V.sum() / L.sum()), curveCI=boot(te.s, lambda w: (V * w).sum() / (L * w).sum()),
                      weekNew=float(nt.week.sum() / nt.loss.sum()), nothingToEarn=float((te.rem == 0).mean()),
                      backTomorrowNew=float((nt.rem == 0).mean()))
    q = pd.qcut(te.dem, 4, labels=False)
    R["value"]["daysBySales"] = [float((te.worth / te.dem)[q == i].sum() / te.rem[q == i].sum()) for i in range(4)]
    R["lead"] = {}
    for lead in (1, 2, 3):
        real = np.maximum(te.rem - (lead - 1), 0) * (te.dem + te.aft) / 2
        R["lead"][lead] = dict(week=float(((HORIZON + 1 - lead) * te.dem).sum() / real.sum()), curve=float(worth(c, te.k, te.dem, lead).sum() / real.sum()))
    # The headline rests on what counts as "back". Two stricter readings of the same outages.
    H = z["H"]; ii, tt = te.i.values, te.t.values; mid = (te.dem + te.aft).values / 2
    nxt = np.stack([H[ii, tt + j] for j in range(1, HORIZON + 1)], 1)
    full = lambda ok: np.where(ok.any(1), ok.argmax(1), HORIZON)
    R["stricter"] = dict(backMeansOutHalfTheDayAtMost=float(W.sum() / (full(nxt <= 8) * mid).sum()),
                         everySoldOutDayThatWeek=float(W.sum() / ((nxt >= 16).sum(1) * mid).sum()))
    # ranking
    from sklearn.ensemble import HistGradientBoostingRegressor as GB
    F = ["k", "av", "dem", "others", "c1"]
    gb = GB(max_iter=200, learning_rate=0.05, min_samples_leaf=100, random_state=0).fit(tr[F], tr.rem)
    rules = dict(random=np.random.RandomState(0).rand(len(te)), demand=te.dem.values, days=te.k.values + te.dem.values * 1e-6,
                 daysTimesDemand=te.k.values * te.dem.values, curve=te.worth.values, model=gb.predict(te[F]) * te.dem.values,
                 perfect=te.loss.values)
    R["ranking"] = dict(cityDays=int(te.groupby(["city", "t"]).ngroups))
    for K in (5, 10, 20):
        pick = {}
        for r, v in rules.items():
            o = te.assign(v=v).sort_values("v", ascending=False, kind="stable")
            pick[r] = np.isin(te.index, o.groupby(["city", "t"]).head(K).index)
        best = L * pick["perfect"]
        R["ranking"][K] = {r: dict(share=float((L * p).sum() / best.sum()),
                                   ci=boot(te.s, lambda w, p=p: (L * p * w).sum() / (best * w).sum())) for r, p in pick.items()}
        d = (L * pick["curve"], L * pick["demand"], best)
        R["ranking"][K]["curveMinusDemand"] = boot(te.s, lambda w: ((d[0] - d[1]) * w).sum() / (d[2] * w).sum())
    # does the demand yardstick hold where the answer is known? hide in-stock days and predict them
    Q = z["Q"]; rng = np.random.RandomState(2); ii = rng.randint(0, len(Q), 300000); tt = rng.randint(CUT, Q.shape[1] - 14, 300000)
    ok = ~out[ii, tt]; ii, tt = ii[ok], tt[ok]
    b = np.stack([Q[ii, tt - j] * ~out[ii, tt - j] for j in range(1, 29)]).sum(0) / np.maximum(np.stack([~out[ii, tt - j] for j in range(1, 29)]).sum(0), 1)
    a = np.stack([Q[ii, tt + j] * ~out[ii, tt + j] for j in range(1, 14)]).sum(0) / np.maximum(np.stack([~out[ii, tt + j] for j in range(1, 14)]).sum(0), 1)
    R["yardstick"] = dict(n=len(ii), predictedOverActual=float(((a + b) / 2).sum() / Q[ii, tt].sum()))
    # other definitions
    R["checks"] = {}
    for name, h in (("out12hours", 12), ("out14hours", 14)):
        y = spells(z, h); a_, b_ = y[y.practice & (y.t < CUT)], y[~y.practice & (y.t >= CUT)]
        ny = y[y.k == 1]
        R["checks"][name] = dict(backTomorrow=float((ny.rem == 0).mean()), week=float(7 * b_.dem.sum() / b_.loss.sum()),
                                 curve=float(worth(curve(a_), b_.k, b_.dem).sum() / b_.loss.sum()))
    R["checks"]["byCity"] = {int(k): dict(n=len(v), week=float(v.week.sum() / v.loss.sum()), curve=float(v.worth.sum() / v.loss.sum()))
                             for k, v in te.groupby("city")}
    (ROOT / "study/results.json").write_text(json.dumps(R, indent=1))
    x.to_pickle(DATA / "spells.pkl")
    print(json.dumps({k: v for k, v in R.items() if k not in ("curve", "curveTest")}, indent=None)[:6000])


if __name__ == "__main__":
    main()
