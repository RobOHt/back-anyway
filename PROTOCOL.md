# Protocol

Written on 2026-12-30, before the numbers in `study/results.json` were made.

**What I had already seen.** A first look at the whole dataset came before this file, including the return curve, and one ranking test on a random half of the stores. So the split below is a check that the rules carry over to other stores and later days. It is not a blind test.

**Data.** FreshRetailNet-50K by Dingdong (CC BY 4.0). 50,000 store items, 898 stores, 97 days, daily sales and the number of hours out of stock between 6:00 and 22:00. Sales are scaled by the publisher, so all worth is in units of that scale, never in money.

**Sold out.** An item is sold out on a day when it was out of stock for all 16 hours.

**What happens without a request.** The dataset holds no record of anybody acting on an alert. It does hold whatever the retailer normally does, including its own replenishment. "Came back anyway" means that.

**Demand.** Mean daily sales on the days of the last 28 that were not sold out.

**What the outage went on to cost.** Days still sold out from tomorrow on, at most 7, times the mean of demand before and demand after. The part after uses days no ranking can see.

**What a request does.** It brings the item back on day L (1 unless said otherwise). It earns only the sold out days from L on that would have happened without it. That is generous, since it assumes every request works.

**Rules compared.** Demand only (the same order as weekly sales at risk). Days out only. Days out times demand. Return curve times demand. A gradient boosted model. Random.

**Split.** The curve is learned on practice stores before day 62 and scored on the other stores from day 62 on. A store is practice when the md5 of its number is even.

**Uncertainty.** 95% intervals from 1,000 resamples of whole stores.
