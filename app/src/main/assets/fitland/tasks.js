/* FitLand: what a card can ask for. Every task reads the logged day (DayFacts, see game/FitLandFacts.kt), nothing is
   ever taken on trust. `late` = it can only be judged when the day is over. `needs` = what has to be switched on or
   known, so nobody gets a task they can't do. Never: eat less, skip, burn off, lose weight. */
'use strict';
(function (root, make) { const r = make(); if (typeof module === 'object' && module.exports) module.exports = r; else root.Tasks = r; })(typeof self === 'undefined' ? this : self, () => {
const H = 60, NOON = 12 * H, sum = (l, f) => l.reduce((a, x) => a + (f(x) || 0), 0), uniq = l => [...new Set(l)];
const word = list => new RegExp('(^|[^a-z])(' + list + ')', 'i');
const WORDS = {
  tea: word('tea\\b|matcha|rooibos|infusion'), herbal: word('herbal|chamomile|camomile|mint tea|peppermint|rooibos|fruit tea|hibiscus|linden|ginger tea|lemon balm'), coffee: word('coffee|espresso|latte|cappuccino|americano|flat white|macchiato|mocha|cold brew'), soda: word('cola|coke|pepsi|soda|fanta|sprite|lemonade|energy drink|red bull|monster|juice|milkshake|smoothie|beer|wine|cocktail'),
  watery: word('soup|broth|cucumber|melon|watermelon|bouillon|borscht|gazpacho'), yoghurt: word('yogh?urt|kefir|cottage cheese|skyr|quark|tvarog|labneh|buttermilk'), soy: word('tofu|tempeh|edamame|soy'), roast: word('grilled|baked|roast|oven|barbecue|bbq'), oily: word('sardine|mackerel|herring|salmon|trout|anchov|sprat'),
  green: word('spinach|broccoli|lettuce|salad|kale|cucumber|zucchini|courgette|peas|green bean|asparagus|rocket|arugula|chard|brussels|avocado|celery|leek|cabbage|bok choy|pak choi|green pepper|edamame|herbs'), berry: word('\\w*berr(y|ies)|currant'), cabbage: word('cabbage|broccoli|cauliflower|kale|brussels|kohlrabi|sauerkraut|kimchi|bok choy|pak choi|romanesco'), purple: word('beet|aubergine|eggplant|red cabbage|blueberr|blackberr|blackcurrant|plum|purple|red onion|radicchio|fig'),
  pickled: word('pickle|ferment|sauerkraut|kimchi|kombucha|miso|kefir|gherkin|olive|capers'), herbs: word('basil|parsley|dill|coriander|cilantro|mint|chives|thyme|rosemary|oregano|sage|tarragon|herbs'), bulbs: word('mushroom|champignon|chanterelle|porcini|onion|garlic|shallot|leek|chive'), wholegrain: word('whole ?grain|whole ?wheat|whole ?meal|rye|oat|buckwheat|bulgur|quinoa|brown rice|barley|spelt|granola|muesli|graham'), oats: word('oat|porridge|rye|buckwheat|muesli|granola'), starch: word('potato|rice|pasta|spaghetti|noodle|gnocchi|couscous|bulgur|macaroni|penne'),
  strength: word('strength|weight|gym|push|pull|squat|deadlift|bench|dumbbell|barbell|calisthenic|plank|kettlebell|resistance|crossfit'), stretch: word('stretch|yoga|pilates|mobility|tai chi|barre'), company: word('family|friend|partner|social|date|colleague|together|company|party'), bowl: word('soup|salad|stew|bowl|curry|ragout|borscht')
};
const has = (n, w) => WORDS[w].test(n);
const parts = F => F.items.flatMap(i => i.ing.length ? i.ing : [{ n: i.n, g: i.g || 'other', w: 0 }]);
const group = (l, ...g) => l.filter(x => g.includes(x.g));
const foods = F => F.items.filter(i => !i.dr), drinks = F => F.items.filter(i => i.dr), type = (F, y) => F.items.filter(i => i.y === y);
const meals = F => uniq(foods(F).filter(i => i.y !== 'snack').map(i => i.m)).map(m => F.items.filter(i => i.m === m));
const wet = F => F.wet || F.drink;      // all water of the day, what the Water page counts
const glasses = F => F.water.filter(w => w.ml >= 120);
const steps = (F, a, b) => F.hours ? sum(F.hours.slice(Math.max(0, a), Math.min(24, b)), x => x) : 0;
const mealAt = (F, y) => { const l = foods(F).filter(i => i.y === y); return l.length ? Math.min(...l.map(i => i.t)) : null; };
const names = (hist, day, back) => { const n = toN(day), s = new Set(); Object.keys(hist || {}).forEach(d => { const k = n - toN(d); if (k > 0 && k <= back) hist[d].forEach(x => s.add(x)); }); return s; };
const toN = d => Math.floor(Date.parse(d + 'T00:00:00Z') / 864e5), low = s => s.toLowerCase().trim();
const PROTEIN = ['meat', 'fish', 'egg', 'legume', 'dairy'], logged = F => foods(F).length > 0;
const lateFrom = (F, h) => (F.bed - h * H + 1440) % 1440, after = (t, from) => (t - from + 1440) % 1440 < 12 * H;

/* [id, the words on the card, the check (F = the day, E = what is known around it), options] */
const T = {
  w: [
    ['w1', 'A glass of water before your first meal', F => { const m = foods(F).map(i => i.t); return m.length && glasses(F).some(g => g.t < Math.min(...m)); }],
    ['w2', 'Two glasses before noon', F => glasses(F).filter(g => g.t < NOON).length > 1],
    ['w3', 'Your water target in six separate glasses', F => wet(F) >= F.waterT && glasses(F).filter((g, i, l) => !i || g.t - l[i - 1].t >= 20).length > 5],
    ['w4', 'Something to drink with every meal', F => meals(F).length > 1 && meals(F).every(m => m.some(i => i.dr) || F.water.some(w => Math.abs(w.t - m[0].t) <= 40)), { late: 1 }],
    ['w5', 'Only water, tea and coffee today', F => F.water.length > 2 && drinks(F).every(i => !has(i.n, 'soda') && i.k <= 120), { late: 1 }],
    ['w6', 'One litre by two o’clock', F => sum(F.water.filter(w => w.t < 14 * H), w => w.ml) >= 1000],
    ['w7', 'Last coffee before two', F => drinks(F).some(i => has(i.n, 'coffee')) && !drinks(F).some(i => has(i.n, 'coffee') && i.t >= 14 * H), { late: 1 }],
    ['w8', 'A herbal tea in the evening', F => drinks(F).some(i => i.t >= 18 * H && has(i.n, 'herbal'))],
    ['w9', 'Soup, cucumber or melon', F => F.items.some(i => has(i.n, 'watery')) || parts(F).some(x => has(x.n, 'watery'))],
    ['w10', 'Tea instead of the second coffee', F => drinks(F).some(i => has(i.n, 'tea')) && drinks(F).filter(i => has(i.n, 'coffee')).length < 2, { late: 1 }],
    ['w11', 'Five glasses, and none after nine', F => glasses(F).length > 4 && !glasses(F).some(g => g.t >= 21 * H), { late: 1 }],
    ['w12', 'Half a litre within two hours of waking up', F => sum(F.water.filter(w => w.t >= F.wake - 30 && w.t <= F.wake + 2 * H), w => w.ml) >= 500],
    ['w13', 'A glass at least every four hours until six', F => { const g = [F.wake + H, ...glasses(F).map(x => x.t).filter(t => t < 18 * H), 18 * H]; return g.length > 4 && g.every((t, i) => !i || t - g[i - 1] <= 4 * H); }, { late: 1 }],
    ['w14', 'A glass of water before every coffee', F => { const c = drinks(F).filter(i => has(i.n, 'coffee')); return c.length > 0 && c.every(i => F.water.some(w => w.pure && w.t < i.t && i.t - w.t <= 2 * H)); }, { late: 1 }],
    ['w15', 'Your water target, like yesterday', (F, E) => E.yesterday && wet(E.yesterday) >= E.yesterday.waterT && wet(F) >= F.waterT],
    ['w16', 'Something warm to drink, without sugar', F => drinks(F).some(i => (has(i.n, 'tea') || has(i.n, 'coffee')) && i.k <= 12)]],
  p: [
    ['p1', '30 grams of protein at breakfast', F => sum(type(F, 'breakfast'), i => i.p) >= 30],
    ['p2', 'Protein spread over three meals', F => meals(F).filter(m => sum(m, i => i.p) >= 20).length > 2],
    ['p3', 'Fish or seafood', F => group(parts(F), 'fish').length > 0],
    ['p4', 'Beans, lentils or chickpeas', F => group(parts(F), 'legume').length > 0],
    ['p5', 'Eggs, any way you like', F => group(parts(F), 'egg').length > 0],
    ['p6', 'Reach your protein', F => F.p >= F.pT],
    ['p7', 'Yoghurt, kefir or cottage cheese', F => parts(F).some(x => has(x.n, 'yoghurt'))],
    ['p8', '25 grams of protein at dinner', F => sum(type(F, 'dinner'), i => i.p) >= 25],
    ['p9', 'Nuts or seeds in something', F => group(parts(F), 'nut').length > 0],
    ['p10', 'Tofu, tempeh or edamame', F => parts(F).some(x => has(x.n, 'soy'))],
    ['p11', 'A protein you have not had this week', (F, E) => { const s = names(E.names, F.d, 7); return group(parts(F), ...PROTEIN).some(x => !s.has(low(x.n))); }],
    ['p12', 'Something grilled, baked or roasted', F => foods(F).some(i => has(i.n, 'roast') && i.p >= 10) || parts(F).some(x => has(x.n, 'roast') && ['meat', 'fish', 'egg', 'legume'].includes(x.g))],
    ['p13', 'One meal with its protein from plants', F => meals(F).some(m => sum(m, i => i.p) >= 15 && !m.flatMap(i => i.ing).some(x => ['meat', 'fish', 'egg', 'dairy'].includes(x.g)))],
    ['p14', 'A snack with ten grams of protein', F => uniq(type(F, 'snack').map(i => i.m)).some(m => sum(F.items.filter(i => i.m === m), i => i.p) >= 10)],
    ['p15', 'Sardines, mackerel, herring or salmon', F => parts(F).some(x => has(x.n, 'oily'))],
    ['p16', 'Something from yesterday, logged again', (F, E) => { const s = names(E.names, F.d, 1); return foods(F).some(i => s.has(low(i.n))); }]],
  t: [
    ['t1', 'Five different vegetables or fruits', F => uniq(group(parts(F), 'veg', 'fruit').map(x => low(x.n))).length > 4],
    ['t2', 'Something green at lunch', F => type(F, 'lunch').flatMap(i => [i, ...i.ing]).some(x => has(x.n, 'green'))],
    ['t3', 'A vegetable you have not had for two weeks', (F, E) => { const s = names(E.names, F.d, 14); return group(parts(F), 'veg').some(x => !s.has(low(x.n))); }],
    ['t4', 'Three vegetables on one plate', F => foods(F).some(i => uniq(group(i.ing, 'veg').map(x => low(x.n))).length > 2)],
    ['t5', 'Fruit as a snack', F => type(F, 'snack').flatMap(i => i.ing.length ? i.ing : [i]).some(x => x.g === 'fruit')],
    ['t6', 'A soup, stew or salad with four vegetables', F => foods(F).some(i => has(i.n, 'bowl') && uniq(group(i.ing, 'veg').map(x => low(x.n))).length > 3)],
    ['t7', 'Reach your fibre', F => F.fib >= F.fibT],
    ['t8', 'Berries, fresh or frozen', F => parts(F).some(x => has(x.n, 'berry'))],
    ['t9', 'Vegetables at breakfast', F => type(F, 'breakfast').flatMap(i => i.ing.length ? i.ing : [i]).some(x => x.g === 'veg')],
    ['t10', 'Vegetables or fruit at three meals', F => meals(F).filter(m => m.flatMap(i => i.ing.length ? i.ing : [i]).some(x => x.g === 'veg' || x.g === 'fruit')).length > 2],
    ['t11', 'Cabbage, broccoli or cauliflower', F => parts(F).some(x => has(x.n, 'cabbage'))],
    ['t12', 'Something purple', F => parts(F).some(x => has(x.n, 'purple'))],
    ['t13', 'Something pickled or fermented', F => parts(F).some(x => has(x.n, 'pickled'))],
    ['t14', 'Fresh herbs in something', F => parts(F).some(x => has(x.n, 'herbs'))],
    ['t15', 'A fruit you have not had for a month', (F, E) => { const s = names(E.names, F.d, 30); return group(parts(F), 'fruit').some(x => !s.has(low(x.n))); }],
    ['t16', 'Mushrooms, onions or garlic', F => parts(F).some(x => has(x.n, 'bulbs'))]],
  m: [
    ['m1', 'Reach your step goal', F => F.steps >= F.stepG],
    ['m2', '3,000 steps before noon', F => steps(F, 0, 12) >= 3000, { needs: 'hours' }],
    ['m3', '1,000 steps in the hour after lunch', F => { const t = mealAt(F, 'lunch'); return t !== null && steps(F, Math.floor(t / 60), Math.floor(t / 60) + 2) >= 1000; }, { needs: 'hours' }],
    ['m4', '500 steps more than yesterday', (F, E) => E.yesterday && E.yesterday.steps > 0 && F.steps >= E.yesterday.steps + 500],
    ['m5', 'Any workout', F => F.work.length > 0],
    ['m6', 'A walk after dinner', F => { const t = mealAt(F, 'dinner'); return t !== null && steps(F, Math.floor(t / 60), Math.floor(t / 60) + 3) >= 800; }, { needs: 'hours' }],
    ['m7', 'A few steps in eight different hours', F => (F.hours || []).filter(h => h >= 200).length > 7, { needs: 'hours' }],
    ['m8', '1,500 steps before nine', F => steps(F, 0, 9) >= 1500, { needs: 'hours' }],
    ['m9', 'A sport you have not logged this month', (F, E) => { const s = names(E.moves, F.d, 30); return F.work.some(w => !s.has(low(w.n))); }],
    ['m10', '2,000 steps within one hour', F => (F.hours || []).some(h => h >= 2000), { needs: 'hours' }],
    ['m11', 'Strength, ten minutes are enough', F => F.work.some(w => has(w.n, 'strength') && w.min >= 10)],
    ['m12', 'Stretching, yoga or pilates', F => F.work.some(w => has(w.n, 'stretch'))],
    ['m13', 'Your step goal by six o’clock', F => steps(F, 0, 18) >= F.stepG, { needs: 'hours' }],
    ['m14', 'Twenty minutes of any exercise', F => sum(F.work, w => w.min) >= 20],
    ['m15', 'Your best step day of this week', (F, E) => F.steps >= 3000 && E.days.filter(x => x.d < F.d && x.d >= E.monday).every(x => F.steps > x.steps), { late: 1 }],
    ['m16', 'A workout and your step goal', F => F.work.length > 0 && F.steps >= F.stepG]],
  f: [
    ['f1', 'Something wholegrain', F => parts(F).some(x => has(x.n, 'wholegrain'))],
    ['f2', 'Cook one of your recipes', F => F.items.some(i => i.ck), { needs: 'planner' }],
    ['f3', 'A dish you have not had for two months', (F, E) => { const s = names(E.names, F.d, 60); return s.size > 20 && foods(F).some(i => !s.has(low(i.n))); }],
    ['f4', 'Breakfast within two hours of waking up', F => { const t = mealAt(F, 'breakfast'); return t !== null && t <= F.wake + 2 * H; }, { needs: 'nofast' }],
    ['f5', 'Dinner before eight', F => { const t = mealAt(F, 'dinner'); return t !== null && t < 20 * H; }],
    ['f6', 'Log every meal when you eat it', F => meals(F).length > 1 && foods(F).every(i => i.now), { late: 1 }],
    ['f7', 'A photo of every meal', F => meals(F).length > 1 && meals(F).every(m => m.some(i => i.ph)), { late: 1 }],
    ['f8', 'Oats, rye or buckwheat', F => parts(F).some(x => has(x.n, 'oats'))],
    ['f9', 'Eat with somebody and tag it', F => F.items.some(i => i.tg.some(t => has(t, 'company'))), { needs: 'company' }],
    ['f10', 'Potatoes, rice or pasta with a vegetable', F => foods(F).some(i => i.ing.some(x => has(x.n, 'starch')) && group(i.ing, 'veg').length > 0)],
    ['f11', 'Breakfast, lunch and dinner, all logged', F => ['breakfast', 'lunch', 'dinner'].every(y => foods(F).some(i => i.y === y)), { needs: 'nofast' }],
    ['f12', 'A dish made of five things or fewer', F => foods(F).some(i => i.ing.length > 1 && i.ing.length < 6)],
    ['f13', 'Lunch before two', F => { const t = mealAt(F, 'lunch'); return t !== null && t < 14 * H; }],
    ['f14', 'Breakfast without anything sweet', F => { const b = type(F, 'breakfast').filter(i => !i.dr); return b.length > 0 && !b.flatMap(i => i.ing.length ? i.ing : [i]).some(x => x.g === 'sweet'); }, { needs: 'nofast' }],
    ['f15', 'Grain, vegetable and protein in one meal', F => meals(F).some(m => { const g = new Set(m.flatMap(i => i.ing).map(x => x.g)); return g.has('grain') && g.has('veg') && PROTEIN.some(x => g.has(x)); })],
    ['f16', 'Two meals at the same time as yesterday, give or take half an hour', (F, E) => E.yesterday && meals(F).filter(m => meals(E.yesterday).some(o => Math.abs(o[0].t - m[0].t) <= 30)).length > 1]],
  n: [
    ['n1', 'Keep your fast', F => F.fast === 1, { late: 1, needs: 'fast' }],
    ['n2', 'Kitchen closed by nine', F => logged(F) && foods(F).every(i => i.t < 21 * H && i.t > 3 * H), { late: 1 }],
    ['n3', 'No caffeine in the eight hours before bed', F => logged(F) && !F.items.some(i => i.caf > 10 && after(i.t, lateFrom(F, 8))), { late: 1 }],
    ['n4', 'Tag how you felt at one meal', F => F.items.some(i => i.fl.length)],
    ['n5', 'Answer your coach’s question', F => F.flags.answered, { needs: 'coach' }],
    ['n6', 'Your new habit', F => F.flags.habit, { late: 1, needs: 'habit' }],
    ['n7', 'Three meals, never more than six hours apart', F => { const t = meals(F).map(m => m[0].t).sort((a, b) => a - b); return t.length > 2 && t.every((x, i) => !i || x - t[i - 1] <= 6 * H); }, { late: 1 }],
    ['n8', 'Plan a meal for tomorrow', F => F.flags.planned, { needs: 'planner' }],
    ['n9', 'Use the snack pause once', F => F.flags.pause],
    ['n10', 'Weigh in', F => F.flags.weighed],
    ['n11', 'Tag where you ate, at every meal', F => meals(F).length > 1 && meals(F).every(m => m.some(i => i.tg.length)), { late: 1 }],
    ['n12', 'Nothing in the two hours before bed', F => logged(F) && !foods(F).some(i => after(i.t, lateFrom(F, 2))), { late: 1 }],
    ['n13', 'Every food limit under its line', F => logged(F) && !F.slips.some(s => ['wisp', 'slick', 'fizz'].includes(s[0])), { late: 1, needs: 'limits' }],
    ['n14', 'A day without a slip', F => F.good && !F.slips.length, { late: 1 }],
    ['n15', 'Read this week’s or yesterday’s overview', F => F.flags.review, { needs: 'coach' }],
    ['n16', 'Two meals with nothing but food you named yourself or cooked', F => foods(F).filter(i => i.ck || i.ph).length > 1]]
};
/* tasks that turned out vague or a repeat are taken out here instead of being renumbered, so old ids stay free */
const OUT = ['n16', 'n15'];
const ALL = Object.entries(T).flatMap(([fam, l]) => l.filter(x => !OUT.includes(x[0])).map(([id, text, ok, o = {}]) => ({ id, fam, text, ok, late: !!o.late, needs: o.needs || null })));
const byId = Object.fromEntries(ALL.map(t => [t.id, t]));
/* E.can = what this person can do: { hours, fast, nofast, limits, habit, coach, planner, company } */
const possible = (t, can) => !t.needs || !!(can && can[t.needs]);
const done = (id, F, E) => { const t = byId[id]; if (!t || !F) return false; try { return !!t.ok(F, { names: {}, moves: {}, days: [], monday: F.d, ...E }); } catch (e) { return false; } };
return { ALL, byId, possible, done, WORDS, has };
});
