# Back Anyway

What was one fix worth? A sold out item gets flagged, somebody requests stock, and sales recover within days. Often they would have recovered anyway.

**Live: https://back-anyway.robinzhongsh2.workers.dev**

![The first evening of the week](docs/uat/chromium-desktop-home.png)

## What it does

- **The week.** Run 20 real stores for seven nights with five urgent requests a night. The next day shows which items were coming back without you, and what each request really added.
- **Let a model pick.** A live model plans the evening from the plain list, or with the return history. It only ticks boxes. You send.
- **Your data.** Drop in a CSV and get your own return curve and the worth of tonight's requests. It runs in the browser and nothing is uploaded.

## What I found

On 50,000 item histories from [FreshRetailNet-50K](https://huggingface.co/datasets/Dingdong-Inc/FreshRetailNet-50K), which records real out of stock hours:

| | |
|---|---|
| Newly sold out items selling again the next day | 71% |
| A week of sales at risk, against what the outage went on to cost | 9.9 times too high (95% interval 9.3 to 10.6). With other readings of "back", 6.7 and 4.6 times |
| The return curve, on stores and weeks it never saw | 1.11 times (1.06 to 1.16) |
| A week of sales at risk on the picks of two models, 80 evening lists | 14.4 and 13.4 times too high |
| Claude Haiku 5.5 valuing those picks | 11.0 times too high |
| Claude Sonnet 5.6 valuing those picks | 5.0 times too high |
| Either one, once it sees the return history | 1.7 times |

The curve is for the value of a request. For the order of the list, days out times daily sales did just as well. The [evidence page](https://back-anyway.robinzhongsh2.workers.dev/evidence) has the intervals and what this does not show. The main limits are that it is one online grocer whose "stores" are local delivery warehouses restocked every morning, and that nobody ran an experiment.

## How it is built

Kotlin on both sides. `engine/` is plain Kotlin that compiles to the JVM and to JavaScript. `worker/` renders HTML with kotlinx.html on Cloudflare Workers, and HTMX swaps it in. There is no database, because a week is just a link. It also works with JavaScript turned off, apart from the model and your own file.

```
study/     Python: the study, the AI planner test, and the export for the site
engine/    Kotlin: return curve, worth of a request, replay, CSV reader
worker/    Kotlin/JS: pages, plus entry.mjs for routing, the model and its daily limit
uat/       walks every flow on a running site
```

## Run it

Needs JDK 21, Node 22 or later, and [uv](https://docs.astral.sh/uv/) for the study.

```
npm install
npm test          # engine on the JVM and on Node, pages on Node
npm run dev       # http://localhost:8787
```

To make the numbers again, put `train.parquet` and `eval.parquet` from the dataset in `.data/`, then:

```
uv run study/study.py
uv run study/export.py
uv run study/agents.py score 80     # `run 80` asks the models again through the Claude Code CLI
```

## How it was tested

- The study is Python and the site is Kotlin. A test makes both compute the curve and the worth for the same 400 items and compares every value.
- The pages read their numbers from the study's output files.
- `uat/flows.mjs` walks every flow in Chromium and WebKit, on a desktop and a phone size, and once without JavaScript. Screenshots are in `docs/uat/`.
- [PROTOCOL.md](PROTOCOL.md) was written before the study's numbers. It says what I had already seen, and what was added later.
- A separate reviewer was asked to break it, and recomputed the study from the raw files. Everything they found is fixed, and most of it is now a test.

MIT licence. The data in `data/`, `public/sample.csv` and the test fixture is cut from FreshRetailNet-50K by Dingdong, CC BY 4.0.
