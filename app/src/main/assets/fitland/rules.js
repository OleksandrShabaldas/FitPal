/* FitLand, the rules. Everything that decides something, and nothing that draws or knows Android.
   Runs in the page and in Node (tools/fitland/test.js), so the balance can be tested without a screen. The state is plain
   data: it is what gets saved. Spec: docs/redesign/game/spec.md */
'use strict';
(function (root, make) { const r = make(typeof module === 'object' && module.exports ? require('./tasks.js') : root.Tasks); if (typeof module === 'object' && module.exports) module.exports = r; else root.Rules = r; })(typeof self === 'undefined' ? this : self, Tasks => {

/* ---------- the pace: one new thing every other visit. S.day counts visits, not calendar days ---------- */
const PACE = { food: 3, choose: 5, foe: 7, deal: 9, build: 11, quest: 13, week: 15, forge: 17, skill: 19, find: 21, boss: 21, arena: 31 };
const knows = (S, k) => S.day >= PACE[k];
const has = (S, k) => S.skills.includes(k);

/* ---------- dates, as 'YYYY-MM-DD' ---------- */
const toN = d => Math.floor(Date.parse(d + 'T00:00:00Z') / 864e5), fromN = n => new Date(n * 864e5).toISOString().slice(0, 10), addDays = (d, n) => fromN(toN(d) + n), between = (a, b) => toN(b) - toN(a);
const weekday = d => (toN(d) + 3) % 7 + 1, monday = d => addDays(d, 1 - weekday(d)), month = d => d.slice(0, 7), year = d => +d.slice(0, 4);      // Monday is 1
const seasonAt = d => ['winter', 'winter', 'spring', 'spring', 'spring', 'summer', 'summer', 'summer', 'autumn', 'autumn', 'autumn', 'winter'][+d.slice(5, 7) - 1];
const season = S => seasonAt(S.date);
const SEASON_LINE = { spring: 'Spring. The ice is gone', summer: 'Summer', autumn: 'Autumn. Trees give twice the wood', winter: 'Winter. The water is frozen, no fish' };

/* ---------- hexes ---------- */
const DIR = [[1, 0], [0, 1], [-1, 1], [-1, 0], [0, -1], [1, -1]];
const key = (q, r) => q + ',' + r, dist = (q, r) => Math.max(Math.abs(q), Math.abs(r), Math.abs(q + r));
const side = (t, k) => t.e[(((k + t.rot) % 6) + 6) % 6];
const all = S => Object.values(S.tiles), at = t => key(t.q, t.r);
const near = (S, t) => DIR.map(([a, b], k) => [S.tiles[key(t.q + a, t.r + b)], k]).filter(x => x[0]);
const own = t => !t.mark || t.joined;
const count = (t, k) => [...t.e].filter(x => x === k).length;
const meets = (a, b) => a === 'v' || b === 'v' || a === b;
/* which sides of a piece would match its neighbours: [direction, does it match, what it is] */
const seams = (S, p) => near(S, p).map(([o, k]) => [k, meets(side(p, k), side(o, (k + 3) % 6)), side(p, k)]);
const REACH = 16, spots = S => { const m = {}; all(S).forEach(t => { if (!own(t)) return; DIR.forEach(([a, b]) => { const q = t.q + a, r = t.r + b, k = key(q, r); if (!S.tiles[k] && dist(q, r) < REACH) m[k] = [q, r]; }); }); return Object.values(m); };
const roll = S => { S.seed = (S.seed * 16807) % 2147483647; return S.seed / 2147483647; };
const pick = (S, a) => a[Math.floor(roll(S) * a.length)];
const copy = x => JSON.parse(JSON.stringify(x));

/* ---------- a day becomes a tile: at most three biomes, each in one piece. 'c' is the city ---------- */
const RING = ['f', 'p', 'm', 't', 'w'], CITY = 2;
/* how much of each kind a day holds. A usual day has about the same of everything, so what stands out is what the day was like */
const amounts = F => ({ f: (F.grain || 0) / 90, t: (F.plants || 0) / 130, p: (F.p || 0) / 38, w: (F.drink || 0) / 600, m: (F.steps || 0) / 3200 + F.work.reduce((a, w) => a + w.min, 0) / 25 });
function shape(d, kinds = 3, sides = 6) {
  const top = RING.filter(k => d[k] > 0).sort((a, b) => d[b] - d[a]).slice(0, kinds), tot = top.reduce((a, k) => a + d[k], 0), n = {}; if (!top.length) return 'p'.repeat(sides); top.forEach(k => { n[k] = Math.max(1, Math.floor(d[k] / tot * sides)); });
  for (let left = sides - top.reduce((a, k) => a + n[k], 0), i = 0; left; i++) { const k = top[i % top.length]; if (left > 0) { n[k]++; left--; } else if (n[k] > 1) { n[k]--; left++; } } return RING.map(k => k.repeat(n[k] || 0)).join('');
}
const mixed = d => shape(d, 2, 6 - CITY) + 'c'.repeat(CITY), FULL = 'cccccc';
const rich = d => { const o = {}; RING.forEach(k => { o[k] = Math.max(1, Math.min(4, Math.round(d[k] || 0))); }); return o; };      // how thick it stands: only for the eye

/* ---------- cities: city sides that touch are one city, and it rises as it grows ---------- */
const TOWNS = ['Ryefield', 'Millbrook', 'Applewick', 'Larkhill', 'Stonebridge', 'Fernside', 'Honeydale', 'Willowby', 'Oatley', 'Brindle', 'Quillon', 'Tarnby', 'Pennycross', 'Moss End', 'Harrow', 'Dunley', 'Copperhill', 'Wren', 'Sallow', 'Eastmere', 'Thistledown', 'Bramley', 'Foxhollow', 'Greywater', 'Marlow', 'Pebbleford', 'Rookwood', 'Saltmarsh', 'Tinderly', 'Underhill', 'Wickham', 'Yarrow', 'Ashcombe', 'Birchley', 'Clovelly', 'Dovecote', 'Elmstead', 'Fallowby', 'Gorsefield', 'Hazelton'];
const RANK = ['', 'Settlement', 'Village', 'Town', 'City', 'Big city', 'Capital'], SIZE = [0, 1, 6, 16, 40, 100, 240], ROOMS = [0, 0, 1, 2, 4, 6, 8], MORE = 150;
const steps = n => { const r = SIZE.filter(x => n >= x).length - 1; return r < 6 ? r : 6 + Math.floor((n - SIZE[6]) / MORE); };      // past a capital it goes on, every 150 sides
const rank = c => Math.min(6, steps(c.sides));
/* two city sides eat one food, and the higher the city, the more it wants */
const EAT = { side: .5, rise: .08 };
const homes = c => Math.ceil(c.sides * EAT.side), luxury = c => Math.floor(c.sides * EAT.rise * (rank(c) - 1)), need0 = c => homes(c) + luxury(c);
const BUILD = {
  well: ['Well', 'food', '+2', 9, 0], shop: ['Workshop', 'wood', '+2', 10, 0], market: ['Market', 'stone', '+2', 12, 2], barn: ['Granary', 'moon', '+3', 9, 2],
  tower: ['Watchtower', 'shield', '', 12, 5], yard: ['Training yard', 'heart', '+5', 14, 6], school: ['School', 'star', '+1', 14, 6], inn: ['Inn', 'clock', '+2', 10, 4]
};
const BUILD_LINE = { well: 'Two more food', shop: 'Two wood every morning', market: 'Two stone every morning', barn: 'Three more hungry nights before people leave', tower: 'Trouble cannot spread to it', yard: 'Five more health', school: 'One skill point, once', inn: 'Quests give you two more days' };
const IMPROVE = { mill: ['Windmill', 'f', 8, 0, 'food', '+2'], port: ['Fishing pier', 'w', 8, 0, 'food', '+2'], saw: ['Sawmill', 't', 6, 2, 'wood', '+1'], dig: ['Quarry', 'm', 10, 0, 'stone', '+1'] };
const LANDMARK = { castle: ['The castle', 'food', '+6'], oak: ['The great oak', 'heart', '+10'], dome: ['The star house', 'star', '+1'] };
const cities = S => Object.values(S.cities);
const cityOf = (S, t) => t && t.city && S.cities[t.city];
const marked = (S, k) => all(S).some(t => t.mark === k && t.joined);
/* the more there is, the dearer the next one: without this a long year drowns in wood. The first four of each kind keep their price. */
const dear = n => 1 + .35 * Math.max(0, n - 3), raised = S => cities(S).reduce((a, c) => a + c.built.length, 0), improved = S => all(S).filter(t => t.up).length;
const buildCost = (S, k) => { const m = dear(raised(S)); return [Math.round(Math.max(1, BUILD[k][3] - (has(S, 'carp') ? 2 : 0)) * m), has(S, 'mason') ? 0 : Math.round(BUILD[k][4] * m)]; }, improveCost = (S, k) => { const m = dear(improved(S)); return [Math.round(IMPROVE[k][2] * m), Math.round(IMPROVE[k][3] * m)]; };
const fresh = S => { const used = cities(S).map(c => c.name).concat(all(S).map(t => t.nm)); for (let i = 0; i < TOWNS.length; i++) { const n = TOWNS[S.names++ % TOWNS.length]; if (!used.includes(n)) return n; } return 'New ' + TOWNS[S.names++ % TOWNS.length]; };
const lives = t => !t.bad && t.e.includes('c');
/* the street goes on where a city side meets a city side */
const link = (S, t, k) => { const o = S.tiles[key(t.q + DIR[k][0], t.r + DIR[k][1])]; return o && lives(t) && lives(o) && side(t, k) === 'c' && side(o, (k + 3) % 6) === 'c' ? o : null; };
const joinedTo = (S, t) => [0, 1, 2, 3, 4, 5].map(k => link(S, t, k)).filter(Boolean);

/* reads the land again: everything connected by streets is one city. Merging and falling apart are the same thing. */
function regroup(S) {
  const out = [], old = S.cities, seen = {}, comps = [], next = {}, taken = {}; const oldest = l => l.slice().sort((a, b) => S.tiles[a].i - S.tiles[b].i)[0];
  all(S).forEach(t => { const k0 = at(t); if (!lives(t) || seen[k0]) return; const comp = [k0]; seen[k0] = 1; for (let i = 0; i < comp.length; i++) joinedTo(S, S.tiles[comp[i]]).forEach(o => { const k = at(o); if (!seen[k]) { seen[k] = 1; comp.push(k); } }); comps.push(comp); });
  const weigh = comp => comp.reduce((a, k) => a + count(S.tiles[k], 'c'), 0);
  comps.map(c => [c, weigh(c)]).sort((a, b) => b[1] - a[1]).forEach(([comp, sides]) => {
    const ids = {}; comp.forEach(k => { const c = S.tiles[k].city; if (c && old[c]) ids[c] = (ids[c] || 0) + 1; }); const l = Object.keys(ids).map(Number).filter(i => !taken[i]).sort((a, b) => comp.includes(old[b].home) - comp.includes(old[a].home) || a - b);
    let c; if (l.length) { c = { ...old[l[0]], tiles: comp, sides }; l.forEach(i => { if (i === l[0] || comp.includes(old[i].home)) taken[i] = 1; });
      l.slice(1).filter(i => comp.includes(old[i].home)).forEach(i => { old[i].built.forEach(b => { if (!c.built.includes(b)) c.built.push(b); }); c.sulk = Math.max(c.sulk, old[i].sulk); c.top = Math.max(c.top, old[i].top); out.push({ t: `${old[i].name} and ${c.name} are one city now`, k: 'merge', city: c.id, at: old[i].home }); S.quests.concat(S.offer || []).forEach(q => { if (q.city === i) q.city = c.id; }); }); if (!comp.includes(c.home)) c.home = oldest(comp); }
    else { const h = oldest(comp), t = S.tiles[h], id = ++S.ids; c = { id, name: t.nm = t.nm || fresh(S), home: h, tiles: comp, sides, built: [], hungry: 0, sulk: 0, top: 1 }; out.push({ t: `${c.name} was founded`, k: 'town', city: id, at: h }); }
    comp.sort((a, b) => (b === c.home) - (a === c.home)); next[c.id] = c; const r = steps(sides); if (r > c.top) { S.xp += r - c.top; c.top = r; out.push({ t: r <= 6 ? `${c.name} is a ${RANK[r].toLowerCase()} now` : `${c.name} keeps growing`, k: 'rank', city: c.id, at: c.home }); }
  });
  all(S).forEach(t => { t.city = 0; }); Object.values(next).forEach(c => c.tiles.forEach(k => { S.tiles[k].city = c.id; })); S.cities = next; S.quests.forEach(q => { if (!next[q.city]) q.city = (cities(S)[0] || {}).id; }); if (S.offer && !next[S.offer.city]) S.offer = null; return out;
}
/* Food is counted in halves, so a sheep or a pond can be half a meal. v says where it comes from. Nothing ever covers land that is already there. */
function yieldOf(S, t) {
  const o = { t: 0, m: 0, v: { f: 0, p: 0, w: 0, g: 0, x: 0, y: 0 } }, v = o.v, now = season(S), ice = now === 'winter' && !has(S, 'ice');
  for (let k = 0; k < 6; k++) { const s = side(t, k); if ('cvx'.includes(s)) continue; if (s === 't') o.t += now === 'autumn' ? 2 : 1; else if (s === 'm') o.m++; else if (s === 'f') v.f += 2; else if (s === 'p') v.p += has(S, 'herd') ? 2 : 1; else if (!ice) v.w += has(S, 'fish') ? 2 : 1;
    if ('fpw'.includes(s) && !(s === 'w' && ice)) { const n = S.tiles[key(t.q + DIR[k][0], t.r + DIR[k][1])]; if (n && !n.bad && !n.wild && own(n) && side(n, (k + 3) % 6) === s) v.g += has(S, 'gold') ? 2 : 1; } }
  if (t.up === 'mill' || t.up === 'port') v.x += 4 + (has(S, 'plough') ? 2 : 0);
  if (t.wild) { o.v = { f: 0, p: 0, w: 0, g: 0, x: v.x, y: Math.floor((v.f + v.p + v.w) / 3) }; o.t = Math.floor(o.t / 2); o.m = Math.floor(o.m / 2); } return o;
}
const sum = v => Object.values(v).reduce((a, x) => a + x, 0), food = o => Math.floor(sum(o.v) / 2);
/* everybody's kitchen: what comes in from where, what is eaten, what is left. Land without a city works for the neighbour who needs it most. */
function feedAll(S) {
  const out = {}, add = (o, t) => { const y = yieldOf(S, t); for (const k in y.v) o.v[k] += y.v[k]; o.t += y.t; o.m += y.m; o.land.push(at(t)); }, big = cities(S).sort((a, b) => b.sides - a.sides || a.id - b.id)[0];
  cities(S).forEach(c => { const o = out[c.id] = { t: 0, m: 0, v: { f: 0, p: 0, w: 0, g: 0, x: 0, y: 0 }, land: [] }; c.tiles.forEach(k => add(o, S.tiles[k])); const castle = c.tiles.some(k => near(S, S.tiles[k]).some(([n]) => n.mark === 'castle' && n.joined)); o.v.well = c.built.includes('well') ? 4 : 0; o.v.soil = has(S, 'soil') ? 2 : 0; o.v.castle = (castle ? 12 : 0) + (c === big && has(S, 'monu') ? all(S).filter(t => t.mark && t.joined && LANDMARK[t.mark]).length * 4 : 0) + (c === big && has(S, 'atlas') ? S.keeps.length * 6 : 0); o.homes = homes(c) - (has(S, 'wed') ? c.tiles.filter(k => S.tiles[k].e === FULL).length : 0); o.lux = luxury(c); o.angry = c.sulk ? 2 : 0; o.need = o.homes + o.lux + o.angry; });
  all(S).filter(t => !t.city && !t.bad && own(t) && t.e[0] !== 'v').map(t => [t, food(yieldOf(S, t))]).sort((a, b) => b[1] - a[1] || a[0].i - b[0].i).forEach(([t]) => { const cs = [...new Set(near(S, t).map(([o]) => o.city))].filter(Boolean).sort((a, b) => (out[b].need - food(out[b])) - (out[a].need - food(out[a])) || a - b); if (cs.length) add(out[cs[0]], t); });
  cities(S).forEach(c => { const o = out[c.id], n = k => c.built.includes(k) ? 1 : 0; o.v.o = (has(S, 'orch') ? Math.floor(o.t / 3) * 2 : 0) + (has(S, 'terr') ? Math.floor(o.m / 4) * 2 : 0); o.food = food(o); o.left = o.food - o.need; o.ok = o.left >= 0; o.dire = !o.ok && o.food < o.need * .75; const on = !o.dire && !c.sulk; o.wood = on ? Math.floor(o.t / 6) + Math.floor(c.sides / 14) + n('shop') * 2 + (has(S, 'guild') ? c.built.length : 0) : 0; o.stone = on ? Math.floor(o.m / 6) + n('market') * 2 + (rank(c) > 3 ? 1 : 0) : 0; });
  return out;
}
const rooms = (S, c) => ROOMS[rank(c)] + (has(S, 'hall') ? 1 : 0), slots = (S, c) => rooms(S, c) - c.built.length;
const canBuild = (S, c, f) => knows(S, 'build') && slots(S, c) > 0 && !f.dire && !c.sulk && Object.keys(BUILD).some(k => !c.built.includes(k) && S.wood >= buildCost(S, k)[0] && S.stone >= buildCost(S, k)[1]);
function build(S, id, k) { const c = S.cities[id], [w, s] = buildCost(S, k); if (S.wood < w || S.stone < s || slots(S, c) < 1 || c.built.includes(k)) return 0; S.wood -= w; S.stone -= s; c.built.push(k); if (k === 'school') S.xp++; return 1; }
function improve(S, tk, k) { const t = S.tiles[tk], I = IMPROVE[k], [w, s] = improveCost(S, k); if (t.up || t.wild || count(t, I[1]) < 2 || S.wood < w || S.stone < s) return 0; S.wood -= w; S.stone -= s; t.up = k; return 1; }
function trade(S, way) { if (way === 'stone') { if (S.wood < 3) return 0; S.wood -= 3; S.stone++; } else { if (S.stone < 1) return 0; S.stone--; S.wood += 2; } return 1; }

/* ---------- you: whole again every morning ---------- */
const maxHp = S => 40 + cities(S).filter(c => c.built.includes('yard')).length * 5 + (marked(S, 'oak') ? 10 : 0) + (has(S, 'boots') ? 8 : 0) + (has(S, 'iron') ? 12 : 0);

/* ---------- skills: five branches, fifty skills. name, what it does, branch, what has to come first ---------- */
const SKILLS = {
  soil: ['Good soil', 'One more food for every city', 'land'], two: ['Two clouds', 'Choose between two tiles each morning', 'land', 'soil'], plough: ['Ploughs', 'Windmills and piers bring one more food', 'land', 'soil'], three: ['Three clouds', 'Choose between three tiles', 'land', 'two'], gold: ['Golden hour', 'Golden edges bring twice the food', 'land', 'plough'], ice: ['Ice fishing', 'Frozen water still feeds', 'land', 'plough'],
  orch: ['Orchards', 'Every three tree sides are one food', 'land', 'three'], herd: ['Herds', 'Pasture feeds as well as fields', 'land', 'gold'], fish: ['Fishermen', 'Water feeds as well as fields', 'land', 'ice'], terr: ['Terraces', 'Every four hill sides are one food', 'land', 'gold'],
  carp: ['Carpenters', 'Buildings cost two wood less', 'folk'], barn: ['Full barns', 'Nobody leaves because of hunger', 'folk', 'carp'], trade: ['Trade', 'Swap wood and stone whenever you like', 'folk', 'carp'], feast: ['Feast', 'A golden week also brings ten wood and five stone', 'folk', 'barn'], hall: ['Town hall', 'Room for one more building everywhere', 'folk', 'trade'], guild: ['Guilds', 'Every building brings one wood', 'folk', 'trade'],
  monu: ['Monuments', 'Every landmark brings two food', 'folk', 'feast'], mason: ['Masons', 'Buildings cost no stone', 'folk', 'hall'], wed: ['Weddings', 'All-city tiles eat one food less', 'folk', 'hall'], bank: ['Savings', 'One wood each morning for every ten you own, five at most', 'folk', 'guild'],
  map: ['Old maps', 'The fog stands back one step more', 'road'], lens: ['Otto’s telescope', 'Guards in the fog are a quarter weaker', 'road', 'map'], cart: ['Carts', 'One wood and one stone every morning', 'road', 'map'], hoard: ['Treasure', 'Every place in the fog brings two skill points', 'road', 'lens'], scouts: ['Scouts', 'Trouble never spreads', 'road', 'cart'], bonds: ['Good neighbours', 'A missed quest is forgiven twice as fast', 'road', 'cart'],
  atlas: ['Atlas', 'Every place you found brings three food', 'road', 'hoard'], bounty: ['Guard dogs', 'Trouble never takes your wood', 'road', 'scouts'], thanks: ['Thank-yous', 'Every finished quest also brings a card', 'road', 'bonds'], post: ['Post', 'You can carry four quests, and each gives a day more', 'road', 'bonds'],
  coat: ['Warm coat', 'Start every fight with six shield', 'guard'], hand: ['Quick hands', 'One more card every turn', 'guard', 'coat'], boots: ['Strong legs', 'Eight more health', 'guard', 'coat'], breath: ['Deep breath', 'One more energy every turn', 'guard', 'hand'], spikes: ['Spikes', 'Whoever hits you takes two', 'guard', 'boots'], wind: ['Second wind', 'Once a day a deadly blow leaves you at one', 'guard', 'boots'],
  calm: ['Calm', 'Three shield at the start of every turn', 'guard', 'breath'], grit: ['Grit', 'Below half health you hit for two more', 'guard', 'spikes'], lunch: ['Packed lunch', 'Heal five after every fight', 'guard', 'wind'], iron: ['Iron bones', 'Twelve more health', 'guard', 'wind'],
  eye: ['Keen eye', 'Four cards lie open instead of three', 'card'], sharp: ['Sharp', 'All your hits do one more', 'card', 'eye'], thick: ['Thick', 'All your shields are one bigger', 'card', 'eye'], spoils: ['Spoils', 'A golden week also brings two cards', 'card', 'sharp'], opener: ['Head start', 'Two more cards on the first turn', 'card', 'sharp'], luck: ['Lucky', 'Every other card comes as a +', 'card', 'thick'],
  twin: ['Echo', 'The first card of a fight works twice', 'card', 'opener'], again: ['Spark', 'Once a fight, an empty hand draws two', 'card', 'spoils'], slim: ['Light pack', 'Six cards are enough for a pack', 'card', 'luck'], master: ['Mastery', 'Cards with +++ cost one less', 'card', 'luck']
};
const BRANCH = { land: 'Land', folk: 'People', road: 'Travel', guard: 'Body', card: 'Cards' };
const deep = k => SKILLS[k][3] ? 1 + deep(SKILLS[k][3]) : 1;
const canLearn = (S, k) => !has(S, k) && S.xp >= deep(k) && (!SKILLS[k][3] || has(S, SKILLS[k][3]));
function learn(S, k) { if (!canLearn(S, k)) return 0; S.xp -= deep(k); S.skills.push(k); return 1; }

/* ---------- cards. 'rain.2' is a Downpour that was merged twice ---------- */
const kind = c => c.split('.')[0], lvl = c => +c.split('.')[1], TOP = 4;
const g = (b, l) => Math.round(b * (1 + .32 * l + .03 * l * l)), few = (b, l) => b + l;      // how a number grows with every merge
const CARDS = {
  jab: ['Jab', 1, 'Hit', '0', l => `Hit ${g(6, l)}`, (f, l) => hit(f, g(6, l))],
  guard: ['Guard', 1, 'Shield', '0', l => `Shield ${g(5, l)}`, (f, l) => arm(f, g(5, l))],
  rain: ['Downpour', 1, 'Hit', 'w', l => `Hit everyone for ${g(4, l)}. Draw 1.`, (f, l) => { f.foes.forEach(e => strike(f, e, g(4, l))); draw(f, 1); }],
  tide: ['Tide', 2, 'Shield', 'w', l => `Shield ${g(10, l)}. One more energy next turn.`, (f, l) => { arm(f, g(10, l)); f.next++; }],
  clear: ['Clear head', 0, 'Trick', 'w', l => `Draw ${few(2, l)}. Once per fight.`, (f, l) => draw(f, few(2, l)), 1],
  ice: ['Cold front', 1, 'Trick', 'w', l => `Every hit you take this turn is ${g(4, l)} smaller. Draw 1.`, (f, l) => { f.less += g(4, l); draw(f, 1); }],
  heavy: ['Heavy hand', 2, 'Hit', 'p', l => `Hit ${g(14, l)}`, (f, l) => hit(f, g(14, l))],
  twice: ['Two eggs', 1, 'Hit', 'p', l => `Hit ${g(4, l)}, twice`, (f, l) => { hit(f, g(4, l)); hit(f, g(4, l)); }],
  grip: ['Salmon strength', 1, 'Trick', 'p', l => `Every hit does ${few(2, l)} more. Once per fight.`, (f, l) => { f.str += few(2, l); emit(f, { k: 'note', t: 'Stronger', c: '#ffb38a' }); }, 1],
  last: ['Last bite', 1, 'Hit', 'p', l => `Hit ${g(6, l)}. Twice as hard when it is below half.`, (f, l) => { const e = aim(f); if (e) hit(f, g(6, l) * (e.hp * 2 < e.max ? 2 : 1)); }],
  thorn: ['Thornhedge', 1, 'Shield', 't', l => `Shield ${g(6, l)}. Whoever hits you takes ${g(4, l)}.`, (f, l) => { f.thorn += g(4, l); arm(f, g(6, l)); }],
  root: ['Deep roots', 2, 'Shield', 't', l => `Shield ${g(11, l)}, and it stays next turn`, (f, l) => { f.keep = 1; arm(f, g(11, l)); }],
  leaf: ['Green cut', 1, 'Hit', 't', l => `Hit ${g(5, l)}. It takes half more for 2 turns.`, (f, l) => { const e = aim(f); hit(f, g(5, l)); if (e && e.hp > 0) { e.soft = Math.max(e.soft, 2); emit(f, { k: 'soft', i: e.i }); } }],
  air: ['Fresh air', 1, 'Shield', 't', l => `Shield ${g(5, l)}. Heal ${few(2, l)}.`, (f, l) => { arm(f, g(5, l)); heal(f, few(2, l)); }],
  boot: ['Run-up', 1, 'Hit', 'm', (l, f) => `Hit ${g(3, l) + (f ? f.plays : 0) * 4}. 4 more for each card played this turn.`, (f, l) => hit(f, g(3, l) + f.plays * 4)],
  wing: ['Sidestep', 0, 'Shield', 'm', l => `Shield ${g(3, l)}`, (f, l) => arm(f, g(3, l))],
  walk: ['Keep walking', 1, 'Shield', 'm', l => `Shield ${g(4, l)} and hit ${g(4, l)}`, (f, l) => { arm(f, g(4, l)); hit(f, g(4, l)); }],
  loaf: ['Warm bread', 0, 'Trick', 'f', l => `${['One', 'One', 'Two', 'Two', 'Three'][l]} more energy.${l % 2 ? ' Draw 1.' : ''} Once per fight.`, (f, l) => { f.en += [1, 1, 2, 2, 3][l]; if (l % 2) draw(f, 1); emit(f, { k: 'note', t: '+ energy', c: '#ffe08a' }); }, 1],
  bowl: ['Good breakfast', 1, 'Trick', 'f', l => `Heal ${g(6, l)}. Once per fight.`, (f, l) => heal(f, g(6, l)), 1],
  slow: ['Slow burn', 1, 'Trick', 'f', l => `Shield ${g(3, l)} at the start of every turn. Once per fight.`, (f, l) => { f.aura += g(3, l); emit(f, { k: 'note', t: 'Warm inside', c: '#a9dcff' }); }, 1],
  moon: ['Quiet night', 1, 'Trick', 'n', l => `Your next hit does double.${l ? ` Shield ${l * 4}.` : ''}`, (f, l) => { f.dbl = 1; if (l) arm(f, l * 4); emit(f, { k: 'note', t: 'Focused', c: '#d8ccff' }); }],
  sleep: ['Deep sleep', 2, 'Shield', 'n', l => `Shield ${g(9, l)}. Heal ${g(4, l)}. Once per fight.`, (f, l) => { arm(f, g(9, l)); heal(f, g(4, l)); }, 1],
  star: ['Good omen', 0, 'Trick', 'n', l => `Next turn, draw ${few(2, l)} more`, (f, l) => { f.more += few(2, l); emit(f, { k: 'note', t: 'Ready', c: '#d8ccff' }); }, 1],
  sticky: ['Sticky', 1, 'Junk', '0', () => 'Does nothing. Play it to get rid of it.', () => {}, 1]
};
const FAM = { w: ['rain', 'tide', 'clear', 'ice'], p: ['heavy', 'twice', 'grip', 'last'], t: ['thorn', 'root', 'leaf', 'air'], m: ['boot', 'wing', 'walk'], f: ['loaf', 'bowl', 'slow'], n: ['moon', 'sleep', 'star'] };
const PACK = 12, PACK_MIN = 8, packMin = S => has(S, 'slim') ? 6 : PACK_MIN, basic = c => kind(c) === 'jab' || kind(c) === 'guard', packed = (S, c) => S.pack.filter(x => x === c).length;
function takeCard(S, k, l = 0) {
  if (!l && has(S, 'luck') && roll(S) < .5) l = 1; const c = k + '.' + l; S.own[c] = (S.own[c] || 0) + 1; if (S.pack.length < PACK) { S.pack.push(c); return [c, 'pack']; }
  const out = ['jab.0', 'guard.0'].sort((a, b) => packed(S, b) - packed(S, a)).find(x => packed(S, x)); if (!out || basic(c)) return [c, 'home']; S.pack.splice(S.pack.indexOf(out), 1); S.pack.push(c); return [c, 'pack'];
}
/* two of the same become one better one, and you decide when */
const canMerge = (S, c) => (S.own[c] || 0) > 1 && lvl(c) < TOP && Object.values(S.own).reduce((a, n) => a + n, 0) > packMin(S);
function merge(S, c) { if (!canMerge(S, c)) return null; const up = kind(c) + '.' + (lvl(c) + 1); S.own[c] -= 2; let out = 0; while (packed(S, c) > S.own[c]) { S.pack.splice(S.pack.indexOf(c), 1); out++; } if (!S.own[c]) delete S.own[c]; S.own[up] = (S.own[up] || 0) + 1; if (out) S.pack.push(up); while (S.pack.length < packMin(S)) { const home = Object.keys(S.own).filter(x => S.own[x] > packed(S, x)).sort((a, b) => basic(a) - basic(b) || lvl(b) - lvl(a))[0]; if (!home) break; S.pack.push(home); } return up; }

/* ---------- card days: Tuesday, Thursday, Saturday. Three cards lie open, each says what it takes (tasks.js) ---------- */
const TASK_REST = 56, CARD_DAYS = [2, 4, 6];
function deal(S, can = {}) {
  S.deal = []; if (!knows(S, 'deal') || !CARD_DAYS.includes(weekday(S.date))) return S.deal; const now = toN(S.date), fam = {}; Tasks.ALL.forEach(t => { if (Tasks.possible(t, can) && now - (S.dealt[t.id] ?? -999) > TASK_REST) (fam[t.fam] = fam[t.fam] || []).push(t); });
  const list = Object.entries(fam).map(x => [...x, x[1].length + roll(S) * 6]).sort((a, b) => b[2] - a[2]).slice(0, has(S, 'eye') ? 4 : 3), blind = Math.floor(roll(S) * list.length * 1.6);
  S.deal = list.map(([f, l], n) => { const t = pick(S, l); S.dealt[t.id] = now; return { id: t.id, fam: f, text: t.text, card: pick(S, FAM[f]) + (n === blind ? '.1' : '.0'), blind: n === blind ? 1 : 0, done: 0, date: S.date }; }); return S.deal;
}
/* looks whether the day has done what a card asks. A day that isn't over only counts for what can't be undone any more. */
function checkDeal(S, F, E, over) { const got = []; S.deal.forEach(t => { const T = Tasks.byId[t.id]; if (t.done || t.date !== F.d || !T || T.late && !over || !Tasks.done(t.id, F, E)) return; t.done = 1; got.push(takeCard(S, kind(t.card), lvl(t.card))); }); return got; }

/* ---------- quests: rare, one bubble over a city, take it or leave it ---------- */
const GOAL = { water: ['w', 'Reach your water target'], veg: ['t', 'Five vegetables or fruits'], protein: ['p', 'Reach your protein'], steps: ['m', 'Reach your step goal'], goal: ['check', 'Stay within your goal'], fast: ['n', 'Keep your fast'], clear: ['sword', 'Win a fight'], match: ['gold', 'Make golden edges'] };
const REWARD = { lake: ['a lake', 'w'], forest: ['a forest', 't'], hills: ['a mountain', 'm'], meadow: ['a meadow', 'p'], fields: ['golden fields', 'f'], skill: ['two skill points'], stone: ['eight stone'], card: ['a + card of your choice'] };
const POOL = [
  { who: 'mila', title: 'A lake for Mila', story: 'She keeps running around the same three puddles.', goal: 'water', count: 3, days: 5, reward: 'lake' },
  { who: 'bruno', title: 'The colour green', story: 'His daughter made a chart, and he is losing.', goal: 'veg', count: 2, days: 4, reward: 'forest' },
  { who: 'otto', title: 'Higher, please', story: 'A chimney hides Saturn. He needs a hill.', goal: 'steps', count: 3, days: 5, reward: 'hills' },
  { who: 'mila', title: 'She already told everybody', story: 'She bet the whole village on you. Nobody asked her to.', goal: 'goal', count: 3, days: 4, reward: 'card' },
  { who: 'otto', title: 'A tidy map', story: 'He draws the land from above, and the corners bother him.', goal: 'match', count: 6, days: 4, reward: 'meadow' },
  { who: 'bruno', title: 'Something under the barn', story: 'It hums. He would look, but the night bus leaves now.', goal: 'clear', count: 1, days: 6, reward: 'skill' },
  { who: 'bruno', title: 'The bus driver’s back', story: 'Twelve hours of sitting. Could you walk for him?', goal: 'steps', count: 2, days: 4, reward: 'stone' },
  { who: 'mila', title: 'Pancakes for forty', story: 'She invited the next village too.', goal: 'protein', count: 2, days: 4, reward: 'fields' },
  { who: 'otto', title: 'The quiet hours', story: 'Somebody’s fridge light keeps going on between his stars.', goal: 'fast', count: 2, days: 4, reward: 'skill' }];
const SULK = 7, questMax = S => has(S, 'post') ? 4 : 3;
/* nobody asks for what can't be done: keeping a fast needs fasting, winning a fight needs somebody to fight */
const doable = (S, goal, can = {}) => goal === 'fast' ? !!can.fast : goal === 'clear' ? all(S).some(t => t.bad) : true;
const free = (S, who) => !(S.mad[who] > S.date) && !S.quests.some(o => o.who === who), extra = S => (cities(S).some(x => x.built.includes('inn')) ? 2 : 0) + (has(S, 'post') ? 1 : 0);
/* what the AI may write a story about: the rules choose who asks, for what, how often and for which reward */
const RANGE = { water: [2, 4], veg: [2, 3], protein: [2, 4], steps: [2, 4], goal: [2, 4], fast: [2, 3], clear: [1, 1], match: [4, 8] };
function wish(S, can) { const who = ['mila', 'otto', 'bruno'].filter(w => free(S, w)), goals = Object.keys(GOAL).filter(k => doable(S, k, can) && !S.quests.some(q => q.goal === k) && k !== S.lastGoal); if (!who.length || !goals.length) return null; const goal = S.lastGoal = pick(S, goals), [a, b] = RANGE[goal], count = a + Math.floor(roll(S) * (b - a + 1)), hard = goal === 'match' ? count > 5 : count > 2; return { who: pick(S, who), goal, count, days: goal === 'match' ? Math.ceil(count / 2) + 1 : goal === 'clear' ? 5 : count + 2, reward: pick(S, Object.keys(REWARD).filter(r => hard || !['skill', 'card'].includes(r))) }; }
function newOffer(S, can) { const c = cities(S).filter(x => !x.sulk), pool = POOL.filter(q => free(S, q.who) && doable(S, q.goal, can)); if (!c.length || !pool.length || S.quests.length >= questMax(S)) return null; const q = pool[S.used++ % pool.length]; S.offer = { ...q, days: q.days + extra(S), id: ++S.ids, city: pick(S, c).id, until: addDays(S.date, 2), done: 0, wish: wish(S, can) }; S.nextOffer = addDays(S.date, 4 + Math.floor(roll(S) * 3)); return S.offer; }
/* the story came back: only the words are the AI's. Anything odd, and the quest from the drawer stays. */
const BANNED = /\b(calorie|kcal|diet|weight|fat|slim|skip|burn|starv|less food|eat less|fasting pill)/i;
function tellStory(S, id, w) { const o = S.offer; if (!o || o.id !== id || !o.wish || !w) return 0; const t = String(w.title || '').trim(), x = String(w.story || '').trim(); if (t.length < 3 || t.length > 42 || x.length < 12 || x.length > 170 || BANNED.test(t + ' ' + x)) { o.wish = null; return 0; } S.offer = { ...o, ...o.wish, days: o.wish.days + extra(S), title: t, story: x, ai: 1, wish: null }; return 1; }
function takeQuest(S) { const q = S.offer; if (!q || S.quests.length >= questMax(S)) return 0; delete q.wish; S.quests.push({ ...q, end: addDays(S.date, q.days - 1) }); S.offer = null; return 1; }
const daysLeft = (S, q) => Math.max(0, between(S.date, q.end));
function pushQuest(S, goal, n) { const out = []; S.quests.slice().forEach(q => { if (q.goal !== goal || !n) return; q.done += n; if (q.done >= q.count) { S.quests.splice(S.quests.indexOf(q), 1); S.quested++; if (has(S, 'thanks')) takeCard(S, randomCard(S)); const r = REWARD[q.reward]; if (r[1]) S.gifts.push(q.reward); else if (q.reward === 'skill') S.xp += 2; else if (q.reward === 'stone') S.stone += 8; else S.choice++; out.push({ t: `${q.title}: done, you get ${r[0]}`, k: 'quest', city: q.city }); } }); return out; }

/* base = the day's goal before its steps and workouts: nobody has to eat those back to be good enough */
/* ---------- the week: a plain sum. For somebody who wants to gain, or to stay the same, "good" is the other way round, or both ---------- */
const weekSum = l => l.reduce((a, d) => a + d.kcal - d.goal, 0);
function goldenWeek(l, aim) { const s = weekSum(l), eaten = l.reduce((a, d) => a + d.kcal, 0), goal = l.reduce((a, d) => a + d.goal, 0), base = l.reduce((a, d) => a + (d.base || d.goal), 0); return aim === 'gain' ? eaten >= base && s <= 600 * l.length : aim === 'same' ? eaten >= base * .9 && s <= goal * .1 : s <= 0; }

/* ---------- trouble ---------- */
const FOES = {
  bulk: { n: 'Bulk', cause: 'calories', hp: 52, why: n => `${n} kcal over`, tip: 'Hit it hard when it winds up, and it trips', acts: [{ hit: 10 }, { grow: 2, block: 8 }, { hit: 13 }, { hit: 30, trip: 17 }] },
  wisp: { n: 'Sugar wisps', cause: 'dessert', hp: 19, many: 3, why: () => 'your dessert limit', tip: 'When one falls, the others get angrier', acts: [{ hit: 5 }, { hit: 4, sticky: 1 }, { hit: 7 }] },
  slick: { n: 'Slick', cause: 'fried food', hp: 54, why: () => 'your fried food limit', tip: 'Slippery: your first card costs one more', acts: [{ hit: 11, slip: 1 }, { block: 11, hit: 7 }, { hit: 17 }, { hit: 9, slip: 1, block: 5 }] },
  moth: { n: 'Night moth', cause: 'your fast', hp: 57, why: () => 'a broken fast', tip: 'It steals cards. You get them back when it falls', acts: [{ hit: 10, steal: 1 }, { hit: 6, times: 2 }, { block: 8, hit: 7, dim: 1 }, { hit: 18, steal: 1 }] },
  fizz: { n: 'Fizz', cause: 'sugary drinks', hp: 60, why: () => 'your sugary drink limit', tip: 'At five it bursts. Every ten damage lets one out', fizz: 1, acts: [{ hit: 8, fizz: 2 }, { hit: 5, times: 2, fizz: 1 }, { block: 9, hit: 6, fizz: 2 }] },
  boss: { n: 'The Grumble', cause: 'the whole month', hp: 135, why: () => 'end of the month', tip: 'It learned a move from everybody who visited you', acts: [{ hit: 11 }, { grow: 2, block: 9 }, { hit: 26, trip: 20 }] }
};
const LEARNED = { bulk: { grow: 2, hit: 8 }, wisp: { hit: 7, sticky: 2 }, slick: { hit: 9, slip: 1 }, moth: { hit: 8, steal: 1 }, fizz: { hit: 6, times: 2 } };
const bads = S => all(S).filter(t => t.bad && !t.guard);
/* how strong you are: better cards, skills, things from the fog, more health */
const FIGHT_SKILL = { coat: 2, hand: 6, breath: 9, spikes: 2, wind: 3, sharp: 4, thick: 4, opener: 2, calm: 5, grit: 3, twin: 3, again: 3, slim: 3, master: 4 };
const might = S => S.pack.reduce((a, c) => a + (basic(c) ? 0 : 1) + lvl(c) * TUNE.lv, 0) + S.skills.reduce((a, k) => a + (FIGHT_SKILL[k] || 0), 0) + S.keeps.length * 2 + (maxHp(S) - 40) / 5 + Math.max(0, 12 - S.pack.length) * .8;
/* trouble grows with you, not with the calendar; a bigger slip makes it bigger, and the first ones are small */
const TUNE = { hp: .02, hp2: .00025, str: .16, str2: .0018, boss: .72, cap: 60, lv: 1.2 };
function makeFoe(S, k, n = 0, size = 1, more = 0) { const F = FOES[k], m = Math.min(TUNE.cap, might(S)), ease = S.won ? S.won < 3 ? .9 : 1 : .72, grow = ease * size * (1 + m * TUNE.hp + m * m * TUNE.hp2) * (1 + S.edge * .07) * (k === 'boss' ? TUNE.boss : 1), hp = Math.max(6, Math.round((F.hp + Math.min(24, n / 40)) * grow - (k === 'boss' ? S.golden * 12 : 0))); return { k, n, why: F.why(n), max: hp, hps: Array(F.many || 1).fill(hp), str: Math.floor((m * TUNE.str + m * m * TUNE.str2) * (k === 'wisp' ? .5 : 1)) - (S.won ? 0 : 2) + more, age: 0 }; }
function infest(S, tk, k, n = 0, guard = 0) { const t = S.tiles[tk], b = t.bad = makeFoe(S, k, n, guard && has(S, 'lens') ? .75 : 1); if (guard) { b.why = 'a guard'; t.guard = 1; } if (!S.met.includes(k) && k !== 'boss') S.met.push(k); return b; }

/* =====================================================================  a fight  =====================================================================
   Nothing here waits or draws. Every call returns the list of what happened, in order, and the page plays it back. */
const emit = (f, e) => f.log.push(e);
const alive = f => f.foes.filter(e => e.hp > 0);
const aim = f => f.foes.find(e => e.i === f.tgt && e.hp > 0) || alive(f)[0];
const plan = (f, e) => e.acts[e.act % e.acts.length];
const fr = f => { f.seed = (f.seed * 16807) % 2147483647; return f.seed / 2147483647; };
const mix = (f, a) => { for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(fr(f) * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; } return a; };
function draw(f, c) { while (c-- > 0) { if (!f.pile.length) { f.pile = mix(f, f.bin); f.bin = []; } if (!f.pile.length || f.hand.length >= 9) return; f.hand.push(f.pile.pop()); } }
function arm(f, v) { v += f.thick; f.arm += v; emit(f, { k: 'arm', v, arm: f.arm }); }
function heal(f, v) { v = Math.min(v, f.max - f.hp); f.hp += v; emit(f, { k: 'heal', v, hp: f.hp }); }
function strike(f, e, v, raw) {
  if (e.hp <= 0) return; if (!raw) { v += f.str + (f.grit && f.hp * 2 < f.max ? 2 : 0); if (e.soft) v = Math.floor(v * 1.5); }
  const b = Math.min(e.block, v), hurt = v - b; e.block -= b; e.hp = Math.max(0, e.hp - hurt); e.took += hurt; emit(f, { k: 'hit', i: e.i, v: hurt, hp: e.hp, block: e.block, raw: raw ? 1 : 0 });
  if (e.fizz !== undefined && hurt) { e.leak += hurt; const was = e.fizz; while (e.leak >= 10 && e.fizz > 0) { e.leak -= 10; e.fizz--; } if (!e.fizz) e.leak = 0; if (was !== e.fizz) emit(f, { k: 'fizz', i: e.i, v: e.fizz }); }
  const a = plan(f, e); if (a.trip && !e.down && e.hp > 0 && e.took >= a.trip) { e.down = 1; e.soft = Math.max(e.soft, 1); emit(f, { k: 'trip', i: e.i }); }
  if (!e.hp) { emit(f, { k: 'die', i: e.i }); if (f.kind === 'wisp') alive(f).forEach(o => { o.str += 2; emit(f, { k: 'grow', i: o.i, v: 2 }); }); if (f.taken.length) { f.bin.push(...f.taken); f.taken = []; } }
}
function hit(f, v) { const e = aim(f); if (!e) return; if (f.dbl) { v *= 2; f.dbl = 0; } emit(f, { k: 'swing', i: e.i }); strike(f, e, v); }
const cost = (f, c) => f.free ? 0 : Math.max(0, CARDS[c.k][1] - (f.master && c.lv > 2 ? 1 : 0)) + (f.slip && !f.plays ? 1 : 0);

/* b = who, tk = where (or null in the arena), first = the hand of the very first lesson */
function begin(S, b, tk = null, first = null) {
  const F = FOES[b.k], keep = k => S.keeps.includes(k), learned = b.k === 'boss' ? S.met.map(k => LEARNED[k]) : [], n = k => has(S, k) ? 1 : 0;
  const acts = b.k === 'boss' ? [F.acts[0], learned[0], F.acts[1], learned[1], learned[2], F.acts[2], learned[3], learned[4]].filter(Boolean) : F.acts;
  const f = { key: tk, kind: b.k, turn: 0, hp: S.hp, max: maxHp(S), arm: 0, coat: n('coat') * 6, en: 0, full: 3 + n('breath'), size: 5 + n('hand'), str: n('sharp'), thick: n('thick'), spikes: n('spikes') * 2, wind: n('wind') && !S.winded ? 1 : 0, thorn: 0, keep: 0, dbl: 0, slip: 0, dim: 0, next: keep('light') ? 1 : 0, more: (keep('wheel') ? 2 : 0) + n('opener') * 2, less: 0, aura: n('calm') * 3, grit: n('grit'), master: n('master'), twin: n('twin'), again: n('again'), plays: 0, free: keep('stones') ? 1 : 0, spore: (keep('shroom') ? 4 : 0) + n('lunch') * 5, tgt: 0, pile: [], bin: [], hand: [], taken: [], over: 0, log: [], seed: Math.floor(roll(S) * 1e9) + 1, from: S.hp,
    foes: b.hps.map((hp, i) => ({ i, hp, max: b.max, block: 0, soft: 0, str: b.str, act: i, took: 0, down: 0, leak: 0, acts, ...(F.fizz ? { fizz: 0 } : {}) })).filter(e => e.hp > 0) };
  let id = 0; f.pile = mix(f, S.pack.map(c => ({ k: kind(c), lv: lvl(c), id: ++id }))); f.ids = id; if (first) first.slice().reverse().forEach(k => { const i = f.pile.findIndex(c => c.k === k && !c.up); if (i >= 0) { const c = f.pile.splice(i, 1)[0]; c.up = 1; f.pile.push(c); } }); turn(f); return f;
}
function turn(f) { f.turn++; if (f.keep !== 1 && f.turn > 1) f.arm = 0; f.keep = 0; f.arm += f.aura + (f.turn === 1 ? f.coat : 0); f.en = Math.max(1, f.full + f.next - f.dim); f.next = f.dim = 0; f.plays = 0; f.thorn = f.spikes; f.less = 0; f.foes.forEach(e => { e.took = 0; }); draw(f, f.size + f.more); f.more = 0; }
function play(f, id, tgt) {
  f.log = []; const c = f.hand.find(x => x.id === id); if (f.over || !c || cost(f, c) > f.en) return null; if (tgt !== undefined) f.tgt = tgt;
  f.en -= cost(f, c); f.free = 0; f.hand.splice(f.hand.indexOf(c), 1); const d = CARDS[c.k]; d[5](f, c.lv); if (f.twin && c.k !== 'sticky') { f.twin = 0; if (alive(f).length) { emit(f, { k: 'note', t: 'Echo', c: '#ffe08a' }); d[5](f, c.lv); } } f.plays++; if (f.again && !f.hand.length) { f.again = 0; draw(f, 2); } if (!d[6]) f.bin.push(c); if (!alive(f).length) f.over = 1; return f.log;
}
function endTurn(f) {
  f.log = []; if (f.over) return f.log; f.bin.push(...f.hand); f.hand = []; f.slip = 0;
  for (const e of alive(f)) {
    const a = plan(f, e); e.block = 0; if (e.down) { e.down = 0; e.act++; if (e.soft) e.soft--; emit(f, { k: 'rest', i: e.i }); continue; }
    const blow = v => { v = Math.max(0, v - f.less); const b = Math.min(f.arm, v); f.arm -= b; v -= b; if (v >= f.hp && f.wind) { v = f.hp - 1; f.wind = 0; f.winded = 1; emit(f, { k: 'note', t: 'Second wind', c: '#b9e58a' }); } f.hp = Math.max(0, f.hp - v); emit(f, { k: 'ouch', i: e.i, v, hp: f.hp, arm: f.arm }); if (f.thorn && e.hp > 0) strike(f, e, f.thorn, 1); };
    if (e.fizz !== undefined) { e.fizz += a.fizz || 0; if (e.fizz >= 5) { e.fizz = 0; e.leak = 0; emit(f, { k: 'burst', i: e.i }); blow(30 + e.str); } else { emit(f, { k: 'fizz', i: e.i, v: e.fizz }); for (let n = 0; a.hit && n < (a.times || 1) && f.hp && e.hp; n++) blow(Math.max(1, a.hit + e.str)); } }
    else for (let n = 0; a.hit && n < (a.times || 1) && f.hp && e.hp; n++) blow(Math.max(1, a.hit + e.str));
    if (!f.hp) { f.over = 2; return f.log; } if (!e.hp) continue;
    if (a.block) { e.block += a.block; emit(f, { k: 'block', i: e.i, block: e.block }); } if (a.grow) { e.str += a.grow; emit(f, { k: 'grow', i: e.i, v: a.grow }); }
    if (a.sticky) { for (let n = 0; n < a.sticky; n++) f.pile.splice(Math.floor(fr(f) * (f.pile.length + 1)), 0, { k: 'sticky', lv: 0, id: ++f.ids }); emit(f, { k: 'note', t: 'Sticky', c: '#ff9dc4' }); }
    if (a.slip) { f.slip = 1; emit(f, { k: 'note', t: 'Slippery', c: '#f2c14e' }); } if (a.dim) { f.dim = 1; emit(f, { k: 'note', t: 'One energy less', c: '#aebcff' }); }
    if (a.steal) { const l = f.pile.map((c, i) => [c, i]).filter(x => x[0].k !== 'sticky').map(x => x[1]); if (l.length) { const c = f.pile.splice(l[Math.floor(fr(f) * l.length)], 1)[0]; f.taken.push(c); emit(f, { k: 'steal', i: e.i, c: c.k }); } }
    if (e.soft) e.soft--; e.act++;
  }
  if (!alive(f).length) f.over = 1; else turn(f); return f.log;
}
const randomCard = S => pick(S, Object.values(FAM).flat());
/* what a finished fight leaves behind. Losing: no more fights today, and everything is whole again tomorrow. */
function settleFight(S, f) {
  const out = [], t = f.key && S.tiles[f.key], b = t && t.bad, lost = f.from - f.hp; if (f.winded) S.winded = 1;
  if (f.over !== 1) { S.edge = Math.max(-2, S.edge - 1); S.hp = 0; S.beaten = 1; if (b) { b.hps = b.hps.map((_, i) => (f.foes.find(e => e.i === i) || { hp: 0 }).hp); b.age = 0; } out.push({ t: 'Enough for today. You are whole again in the morning', at: f.key, k: 'lose' }); return out; }
  const clean = lost <= 8; if (clean) S.edge = Math.min(5, S.edge + 1); S.hp = Math.min(maxHp(S), f.hp + f.spore); delete t.bad; S.won++; /* trouble you called yourself only gives the land back and a little wood: going over must never be a way to earn */ const w = 3, s = t.guard ? 3 : 0, x = t.guard ? 2 : b.k === 'boss' ? 3 : 0; S.wood += w; S.stone += s; S.xp += x; f.gain = { wood: w, stone: s, xp: x };
  if (t.guard) { delete t.guard; t.joined = 1; if (S.keeps.includes(t.mark)) { S.xp++; S.wood += 10; S.stone += 10; f.gain.wood += 10; f.gain.stone += 10; f.gain.xp++; } else S.keeps.push(t.mark); if (has(S, 'hoard')) S.xp += 2; out.push({ t: `${SITES[t.mark][0]} is yours`, at: f.key, k: 'site' }); } else if (b.k === 'boss') { S.boss = 2; S.landmarks++; out.push({ t: 'The Grumble is gone', k: 'boss' }); }
  out.push(...pushQuest(S, 'clear', 1), ...regroup(S)); return out;
}

/* ---------- the arena: opens after the first perfect month. Wave after wave, the pot grows, dying costs half of it ---------- */
const RUN = { from: .35, step: .08, str0: -9, str: 1.4, heal: 4 };
function arenaNext(S) { const r = S.run = S.run || { wave: 0, pot: { wood: 0, stone: 0, xp: 0, cards: [] }, last: '' }; r.wave++; const k = pick(S, ['bulk', 'wisp', 'slick', 'moth', 'fizz'].filter(x => x !== r.last)); r.last = k; r.foe = makeFoe(S, k, 0, RUN.from + r.wave * RUN.step, Math.floor(RUN.str0 + r.wave * RUN.str)); return r.foe; }
function arenaWon(S, f) { const r = S.run, w = r.wave, g0 = { wood: 2 + w, stone: 1 + Math.floor(w / 2), xp: w % 4 ? 0 : 1, card: w % 3 ? null : randomCard(S) + (w > 5 ? '.1' : '.0') }; S.hp = Math.min(maxHp(S), f.hp + f.spore + RUN.heal); if (f.winded) S.winded = 1; r.pot.wood += g0.wood; r.pot.stone += g0.stone; r.pot.xp += g0.xp; if (g0.card) r.pot.cards.push(g0.card); S.best = Math.max(S.best, w); return g0; }
function arenaEnd(S, died) { const p = S.run.pot, h = x => died ? Math.floor(x / 2) : x, got = { wood: h(p.wood), stone: h(p.stone), xp: h(p.xp), cards: p.cards.slice(0, h(p.cards.length)) }; S.wood += got.wood; S.stone += got.stone; S.xp += got.xp; got.cards = got.cards.map(c => takeCard(S, kind(c), lvl(c))[0]); if (died) { S.hp = 0; S.beaten = 1; } S.run = null; return got; }

/* ---------- places in the fog, each one guarded. The first four are found once; after that the fog hides treasure ---------- */
const SITES = { light: ['The lighthouse', 'One more energy on the first turn', 'wwwwww'], shroom: ['The big mushroom', 'Heal four after every fight', 'tttttt'], stones: ['The humming stones', 'The first card of a fight is free', 'mmmmmm'], wheel: ['The forgotten wheel', 'Two more cards on the first turn', 'pppppp'] };
const HIDDEN = [[4, -2, 'light', 'moth'], [-4, 2, 'shroom', 'slick'], [1, 4, 'stones', 'bulk'], [-2, -3, 'wheel', 'fizz'], [-6, 6, 'stones', 'wisp'], [7, 0, 'shroom', 'bulk'], [2, -8, 'light', 'slick'], [-8, 1, 'wheel', 'moth'], [4, 6, 'light', 'fizz'], [-3, 11, 'shroom', 'bulk'], [11, -5, 'stones', 'moth'], [-11, 8, 'wheel', 'slick']];
function reveal(S) {
  if (!knows(S, 'find')) return null; const back = has(S, 'map') ? 3 : 2; let found = null;
  S.sites.forEach(s => { if (s.shown || found) return; if (S.tiles[key(s.q, s.r)]) { s.shown = 1; return; } const d = Math.min(...all(S).filter(own).map(t => dist(s.q - t.q, s.r - t.r))); if (d <= back) { s.shown = 1; S.tiles[key(s.q, s.r)] = { q: s.q, r: s.r, e: SITES[s.k][2], rot: 0, amt: {}, i: ++S.placed, mark: s.k, season: season(S) }; infest(S, key(s.q, s.r), s.g, 0, 1); found = s; } }); return found;
}

/* =====================================================================  a day  ===================================================================== */
/* old = the land of the year before: whoever has played one doesn't need the lessons again */
function create(date, seed = 11, old = null) {
  const S = { v: 1, start: date, date, next: date, until: (+date.slice(5, 7) === 12 ? year(date) + 1 : year(date)) + '-12-31', day: 1, seed, ids: 0, placed: 0, wood: 3, stone: 0, xp: 0, names: Math.floor(seed % 17), skills: [], keeps: [], hp: 40, beaten: 0, own: { 'jab.0': 5, 'guard.0': 5 }, pack: [...Array(5).fill('jab.0'), ...Array(5).fill('guard.0')], tiles: {}, cities: {}, queue: [], quests: [], offer: null, nextOffer: null, used: Math.floor(seed % 9), quested: 0, mad: {}, gifts: [], choice: 0, deal: [], dealt: {}, earned: [], golden: 0, landmarks: 0, met: [], clean: 0, goods: 0, won: 0, edge: 0, bossMonth: month(date), boss: 0, arena: 0, best: 0, run: null, seen: [], weekSeen: monday(date),
    sites: HIDDEN.map(([q, r, k, g]) => ({ q, r, k, g })) };
  if (old) { S.day = 40; S.seen = old.seen.slice(); S.best = 0; }
  S.tiles['0,0'] = { q: 0, r: 0, e: 'fftwcc', rot: 5, amt: { f: 2, t: 2, w: 2 }, i: ++S.placed, season: seasonAt(date) }; S.tiles['0,-1'] = { q: 0, r: -1, e: 'fffppp', rot: 1, amt: { f: 2, p: 2 }, i: ++S.placed, season: seasonAt(date) }; regroup(S); return S;
}
/* what a finished day is worth as land */
function pieceOf(S, F, slips) { const a = amounts(F), good = F.good ? 1 : 0; return { date: F.d, e: good ? mixed(a) : shape(a), a, amt: rich(a), good, over: F.over || 0, low: F.low ? 1 : 0, short: F.short || 0, season: seasonAt(F.d), slips: slips ? F.slips.slice(0, 2) : [] }; }
const goalsOf = F => [(F.wet || F.drink) >= F.waterT && 'water', new Set(F.items.flatMap(i => i.ing).filter(x => x.g === 'veg' || x.g === 'fruit').map(x => x.n.toLowerCase())).size > 4 && 'veg', F.p >= F.pT && 'protein', F.steps >= F.stepG && 'steps', F.good && 'goal', F.fast === 1 && 'fast'].filter(Boolean);
/* one finished day: its tile waits in the queue, quests and cards hear about it. A day without food logged leaves nothing. */
function logDay(S, F, E = {}) {
  const out = [], knowsTrouble = S.day + 1 >= PACE.foe; S.earned.push(...checkDeal(S, F, E, true)); if (!F.logged) return out;
  if (F.slips.length) S.clean = 0; else S.clean++; goalsOf(F).forEach(g0 => out.push(...pushQuest(S, g0, 1)));
  if (F.good) { S.goods++; if (S.goods % 5 === 0) { S.xp++; out.push({ t: 'Five good days: a skill point', k: 'good' }); } }
  S.queue.push(pieceOf(S, F, knowsTrouble)); if (S.gifts.length) { const x = S.gifts.shift(); S.queue.push({ date: F.d, e: REWARD[x][1].repeat(6), gift: REWARD[x][0], amt: { [REWARD[x][1]]: 4 }, good: 0, season: seasonAt(F.d), slips: [] }); } return out;
}
/* what lies in your hand now, and what it could be: after a good day a whole city tile, or land with a piece of city */
const piece = S => S.queue[0] || null;
function options(S, p) { if (!p || p.gift || p.mark) return p ? [p.e] : []; const a = p.a || {}, big = RING.slice().sort((x, y) => (a[y] || 0) - (a[x] || 0)), more = []; if (has(S, 'two')) { const b = { ...a }; b[big[1]] = 0; more.push(p.good ? mixed(b) : shape(b)); } if (has(S, 'three')) { const b = { ...a }; b[big[0]] = 0; more.push(p.good ? mixed(b) : shape(b)); } return [p.e, ...more].filter((x, i, l) => l.indexOf(x) === i); }
function place(S, q, r, rot, e) {
  const p = S.queue.shift(), out = [], tk = key(q, r), t = { q, r, e, rot: ((rot % 6) + 6) % 6, amt: p.amt || {}, i: ++S.placed, season: p.season, d: p.date }; if (p.mark) { t.mark = p.mark; t.joined = 1; }
  const n = seams(S, t).filter(x => x[1]).length; S.tiles[tk] = t; if (p.mark) { if (p.mark === 'dome') S.xp++; out.push({ t: `${p.mark === 'arena' ? 'The arena' : LANDMARK[p.mark][0]} stands`, at: tk, k: 'site' }); return out; }
  if (n && knows(S, 'build')) { S.wood += n; out.push({ t: `${n} golden ${n > 1 ? 'edges' : 'edge'}`, at: tk, k: 'wood', wood: n }); } out.push(...pushQuest(S, 'match', n));
  if (p.good) { const w = near(S, t).map(x => x[0]).filter(x => x.wild && !x.bad); w.forEach(x => { x.wild = 0; }); if (w.length) out.push({ t: 'Your good day tidied the wild land beside it', at: at(w[0]), k: 'good' }); } else if (!p.gift) t.wild = 1;
  /* never more than five at once: whoever comes back after a bad month finds a mess, not a lost land */
  p.slips.forEach(([k, v], i) => { if (bads(S).length > 4) return; const o = i ? near(S, t).map(x => x[0]).find(x => !x.bad && !x.mark && !(x.q === 0 && x.r === 0)) : t; if (o) { infest(S, at(o), k, v); out.push({ t: `${FOES[k].n} moved in: ${FOES[k].why(v)}`, at: at(o), k: 'foe' }); } });
  out.push(...regroup(S)); const f = reveal(S); if (f) out.push({ t: `Out of the fog: ${SITES[f.k][0].toLowerCase()}`, at: key(f.q, f.r), k: 'site' }); return out;
}
/* what a spot would mean, before you let go */
function preview(S, q, r, rot, e) {
  const p = piece(S); if (!p || p.mark || !knows(S, 'food')) return null; const was = feedAll(S), X = copy(S), t0 = key(q, r); X.queue[0].slips = []; place(X, q, r, rot, e); const now = feedAll(X), t = X.tiles[t0], id = t.city || (cities(S).filter(c => X.cities[c.id] && now[c.id].land.includes(t0)).map(c => c.id)[0]), tidy = !!p.good && near(S, { q, r }).some(([o]) => o.wild && !o.bad); if (!id) return { none: 1, tidy };
  const b = now[id], c = X.cities[id], old = cities(S).filter(o => t.city ? c.tiles.includes(o.home) : o.id === id), f0 = old.reduce((a, o) => a + was[o.id].food, 0), n0 = old.reduce((a, o) => a + was[o.id].need, 0); return { id, name: c.name, brings: b.food - f0, eats: b.need - n0, left: b.left, was: f0 - n0, ok: b.ok, sides: c.sides, more: c.sides - old.reduce((a, o) => a + o.sides, 0), rank: rank(c), up: old.length > 0 && rank(c) > Math.max(...old.map(rank)), joins: t.city ? old.length : 0, tidy };
}
/* the night: everybody eats, trouble does its thing */
function night(S) {
  const out = [], feed = feedAll(S); let w = 0, s = 0, gone = 0;
  if (knows(S, 'food')) cities(S).forEach(c => { const f = feed[c.id]; if (c.sulk) { c.sulk = Math.max(0, c.sulk - (has(S, 'bonds') ? 2 : 1)); if (!c.sulk) out.push({ t: `${c.name} has forgiven you`, city: c.id, k: 'good' }); } w += f.wood; s += f.stone; if (f.ok) { c.hungry = 0; return; }
    if (!f.dire) { c.hungry = 0; return; } c.hungry++; const end = c.built.includes('barn') ? 6 : 3; if (c.hungry < end || has(S, 'barn') || !knows(S, 'build')) { out.push({ t: `${c.name} is hungry`, city: c.id, k: 'bad' }); return; }
    c.hungry = 1; const edge = c.tiles.filter(k => k !== c.home).sort((a, b) => joinedTo(S, S.tiles[a]).length - joinedTo(S, S.tiles[b]).length || S.tiles[b].i - S.tiles[a].i)[0]; if (!edge) return; const t = S.tiles[edge]; t.e = t.e.replace(/c/g, 'x'); gone = 1; out.push({ t: `Part of ${c.name} packed up and left`, at: edge, k: 'bad' }); });
  if (gone) regroup(S); all(S).forEach(t => { if (t.bad) return; if (t.up === 'saw') w++; if (t.up === 'dig') s++; }); if (has(S, 'cart')) { w++; s++; } if (has(S, 'bank')) w += Math.min(5, Math.floor(S.wood / 10)); if (!knows(S, 'build')) w = s = 0;
  if (w || s) out.push({ t: `Your land gave ${[w && w + ' wood', s && s + ' stone'].filter(Boolean).join(' and ')}`, k: 'gain', wood: w, stone: s }); S.wood += w; S.stone += s; let spread = 0;
  bads(S).forEach(t => { if (t.bad.k === 'boss') return; t.bad.age++; if (S.wood && knows(S, 'build') && !has(S, 'bounty')) S.wood--; if (t.bad.age > 2 && bads(S).length < 4 && !has(S, 'scouts')) { const o = near(S, t).map(x => x[0]).find(x => !x.bad && !x.mark && !(x.q === 0 && x.r === 0) && !(cityOf(S, x) && cityOf(S, x).built.includes('tower'))); if (o) { t.bad.age = 0; infest(S, at(o), t.bad.k, 0).why = 'it spread'; spread = 1; out.push({ t: `${FOES[t.bad.k].n} spread`, at: at(o), k: 'foe' }); } } });
  if (spread) regroup(S); return out;
}
/* a new day of play: whole again, new cards, new offers, the week's and the month's verdict */
function morning(S, today, env, slept) {
  const out = [], was = season(S); S.date = today; S.day++; S.hp = maxHp(S); S.beaten = 0; S.winded = 0; if (season(S) !== was) out.push({ t: SEASON_LINE[season(S)], k: 'season' });
  if (slept > 0) S.quests.forEach(q => { q.end = addDays(q.end, slept); });
  S.quests.slice().forEach(q => { if (today > q.end) { S.quests.splice(S.quests.indexOf(q), 1); S.mad[q.who] = addDays(today, 28); const c = S.cities[q.city]; if (c) { c.sulk = SULK; out.push({ t: `You missed it. ${c.name} is offended for a week`, city: c.id, k: 'bad' }); } } });
  if (S.offer && today > S.offer.until) S.offer = null; if (knows(S, 'quest') && !S.offer && (!S.nextOffer || today >= S.nextOffer)) newOffer(S, env.can);
  const mon = monday(today); if (mon > S.weekSeen) { S.weekSeen = mon; const from = addDays(mon, -7), l = env.days.filter(d => d.d >= from && d.d < mon && d.logged); if (knows(S, 'week') && S.start <= from && l.length > 5) { const gold = goldenWeek(l, env.aim), v = weekSum(l); if (gold) { S.golden++; S.landmarks++; S.xp += 2 + (marked(S, 'dome') ? 1 : 0); if (has(S, 'feast')) { S.wood += 10; S.stone += 5; } if (has(S, 'spoils')) { takeCard(S, randomCard(S)); takeCard(S, randomCard(S)); } } out.push({ t: gold ? 'A golden week' : `Last week ended ${Math.round(Math.abs(v)).toLocaleString('en')} kcal ${v > 0 ? 'over' : 'under'}`, k: gold ? 'gold' : 'week' }); } }
  const last = month(addDays(today, 1)) !== month(today), due = last ? month(today) : month(addDays(today.slice(0, 8) + '01', -1)); if (knows(S, 'boss') && due > S.bossMonth && !all(S).some(t => t.bad && t.bad.k === 'boss')) { S.bossMonth = due; bossComes(S); out.push({ t: 'The end of the month. The ground is shaking', k: 'boss' }); }
  if (S.clean >= 30 && !S.arena) { S.arena = 1; out.push({ t: 'Thirty days without a slip. The arena opens', k: 'gold' }); } deal(S, env.can); return out;
}
const SLEEPS = 3;
/* Opening the game. env = { today, days: [facts since S.next, and the last two weeks], names, moves, aim, can }. Returns the lines to tell. */
function open(S, env) {
  const near0 = d => ({ names: env.names || {}, moves: env.moves || {}, days: env.days, monday: monday(d), yesterday: env.days.find(x => x.d === addDays(d, -1)) }), today = env.days.find(d => d.d === env.today), out = [];
  if (env.today > S.date) { const gap = between(S.date, env.today); env.days.filter(d => d.d >= S.next && d.d < env.today).forEach(F => out.push(...logDay(S, F, near0(F.d)))); S.next = env.today; for (let i = 0; i < Math.min(gap, SLEEPS); i++) out.push(...night(S)); out.push(...morning(S, env.today, env, Math.max(0, gap - SLEEPS))); S.away = gap; }
  S.queue.forEach(p => { if (!p.a) return; const F = env.days.find(d => d.d === p.date); if (F && F.logged && !p.fixed) Object.assign(p, pieceOf(S, F, p.slips.length || S.day >= PACE.foe)); });      // a meal added late still counts while the tile is in your hand
  if (today) S.earned.push(...checkDeal(S, today, near0(env.today), false)); return out;
}
/* the very first time: yesterday if it was logged, otherwise a tile to begin with */
function begin1(S, env) { const y = env.days.find(d => d.d === addDays(env.today, -1)); if (y && y.logged) logDay(S, y); else S.queue.push({ date: env.today, e: 'ffttcc', fixed: 1, starter: 1, amt: { f: 3, t: 2 }, good: 1, season: seasonAt(env.today), slips: [] }); S.queue.forEach(p => { p.slips = []; }); S.next = env.today; return S; }
function landmark(S, k) { if (k === 'arena') S.arena = 2; else S.landmarks--; S.queue.unshift({ date: S.date, e: 'vvvvvv', amt: {}, good: 0, season: season(S), slips: [], mark: k }); }
function refill(S, tk) { const t = S.tiles[tk]; if (!t.e.includes('x') || S.wood < 10) return 0; S.wood -= 10; t.e = t.e.replace(/x/g, 'c'); return regroup(S); }
function bossComes(S) { S.boss = 1; const far = all(S).filter(t => !t.bad && !t.mark && !(t.q === 0 && t.r === 0)).sort((a, b) => dist(b.q, b.r) - dist(a.q, a.r))[0]; if (!far) return null; infest(S, at(far), 'boss'); regroup(S); return at(far); }

/* ---------- a stand-in player: for the tests, and for jumping ahead in the page ---------- */
function bestSpot(S) {
  const p = piece(S), es = !p ? [] : p.good ? [p.e, FULL] : [p.e]; let best = null;
  for (const e of es) { const l = []; for (const [q, r] of spots(S)) for (let rot = 0; rot < 6; rot++) { const n = seams(S, { q, r, e, rot }); l.push({ q, r, rot, e, v: n.reduce((a, x) => a + (x[1] ? x[2] === 'c' ? 3 : 1.1 : x[2] === 'c' ? -.6 : 0), 0) + n.length * .5 - dist(q, r) * .3 }); } l.sort((a, b) => b.v - a.v);
    if (es.length < 2 || !knows(S, 'choose')) { if (!best) best = l[0]; continue; } for (const s of l.slice(0, 7)) { const x = preview(S, s.q, s.r, s.rot, e), v = s.v * .5 + (!x || x.none ? -3 : (x.left >= 1 ? x.more * .6 : x.ok ? x.more * .3 : -6) + x.sides * .12); if (!best || v > best.v) best = { ...s, v }; } } return best;
}
function shop(S) {
  const f = feedAll(S); cities(S).forEach(c => { if (!knows(S, 'build') || !f[c.id].ok) return; const k = ['well', 'shop', 'yard', 'market', 'school', 'barn', 'inn', 'tower'].find(b => !c.built.includes(b)); if (k && slots(S, c) > 0) build(S, c.id, k); });
  if (knows(S, 'build')) all(S).forEach(t => { if (t.wild || t.bad || t.up || !own(t)) return; const by = cityOf(S, t) || near(S, t).map(([o]) => cityOf(S, o)).find(Boolean); if (by && f[by.id] && f[by.id].left < 6) { if (count(t, 'f') > 1) improve(S, at(t), 'mill'); else if (count(t, 'w') > 1) improve(S, at(t), 'port'); } });
  for (const k of ['soil', 'coat', 'eye', 'hand', 'sharp', 'carp', 'plough', 'boots', 'breath', 'cart', 'gold', 'herd', 'thick', 'calm']) if (knows(S, 'skill')) learn(S, k); if (knows(S, 'forge')) Object.keys(S.own).forEach(c => { while (merge(S, c)); });
}
const DUEL = {
  /* plays whatever comes first */
  careless(f) { for (let i = 0; !f.over && i < 60; i++) { let c; while (!f.over && (c = f.hand.filter(x => cost(f, x) <= f.en)[0])) play(f, c.id); if (!f.over) endTurn(f); } return f; },
  /* looks at the sign above the enemy and shields when it has to */
  sensible(f) { for (let i = 0; !f.over && i < 60; i++) { for (;;) { if (f.over) break; const coming = alive(f).reduce((a, e) => { const p = plan(f, e); return a + (e.down ? 0 : (p.hit || 0) * (p.times || 1) + (p.hit ? e.str : 0) + (e.fizz !== undefined && e.fizz + (p.fizz || 0) >= 5 ? 30 : 0)); }, 0), can = f.hand.filter(x => cost(f, x) <= f.en); if (!can.length) break; const of = k => can.filter(c => CARDS[c.k][2] === k), weak = alive(f).sort((a, b) => a.hp - b.hp)[0]; const c = of('Trick')[0] || (coming > f.arm + 4 ? of('Shield')[0] : null) || of('Hit').sort((a, b) => cost(f, b) - cost(f, a))[0] || can[0]; play(f, c.id, weak && weak.i); } if (!f.over) endTurn(f); } return f; },
  /* tries many orders of its hand and keeps the best one */
  clever(f) {
    const worth = x => { const y = copy(x); if (!y.over) endTurn(y); if (y.over === 1) return 1e4 + y.hp * 10; if (y.over === 2) return -1e4; return y.hp * 1.5 - alive(y).reduce((a, e) => a + e.hp + 8 + e.str * 2 + (e.fizz || 0) * 3, 0) - y.taken.length * 4 + y.str * 6 + y.aura * 4; };
    for (let i = 0; !f.over && i < 60; i++) { let best = { v: -1e9, seq: [] }, left = 220; const go = (x, seq) => { if (left-- < 0) return; const v = worth(x); if (v > best.v) best = { v, seq }; if (x.over) return; const seen = new Set(); x.hand.forEach(c => { if (cost(x, c) > x.en) return; const id = c.k + c.lv; if (seen.has(id)) return; seen.add(id); const t = CARDS[c.k][2] === 'Hit' && alive(x).length > 1 ? alive(x).sort((a, b) => a.hp - b.hp)[0].i : undefined, y = copy(x); play(y, c.id, t); go(y, [...seq, [c.id, t]]); }); }; go(f, []); best.seq.forEach(([id, t]) => play(f, id, t)); if (!f.over) endTurn(f); } return f;
  }
};

return { PACE, knows, has, toN, addDays, between, weekday, monday, month, season, seasonAt, DIR, key, at, dist, side, all, near, own, count, seams, spots, roll, copy, amounts, shape, mixed, FULL, piece, options, RANK, SIZE, ROOMS, rank, steps, homes, luxury, sum, BUILD, BUILD_LINE, IMPROVE, LANDMARK, cities, cityOf, link, joinedTo, lives, buildCost, improveCost, feedAll, food, yieldOf, rooms, slots, canBuild, build, improve, trade, maxHp, SKILLS, BRANCH, deep, canLearn, learn, CARDS, FAM, PACK, PACK_MIN, packMin, TOP, kind, lvl, basic, packed, takeCard, canMerge, merge, deal, checkDeal, CARD_DAYS, GOAL, REWARD, POOL, questMax, SULK, newOffer, wish, tellStory, takeQuest, daysLeft, pushQuest, weekSum, goldenWeek, FOES, bads, infest, might, makeFoe, TUNE, EAT, LEARNED, RUN, aim, alive, plan, cost, begin, play, endTurn, settleFight, randomCard, arenaNext, arenaWon, arenaEnd, SITES, reveal, create, begin1, open, logDay, goalsOf, place, preview, night, morning, landmark, refill, regroup, bossComes, bestSpot, shop, DUEL };
});
