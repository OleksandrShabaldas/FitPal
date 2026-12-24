/* FitLand: the only file that knows Android. The app offers `FitLandHost` (LandScreen.kt) and talks back through
   window.FitLand: boot, facts, story, insets, back, pause, resume. Without the app every call does nothing. */
'use strict';
window.Host = (() => {
  const A = window.FitLandHost, call = (name, ...a) => { try { if (A && A[name]) A[name](...a); } catch (e) { console.error(e); } }; let last = '';
  return {
    ready: () => call('ready'), save: s => call('save', s), archive: (s, picture) => call('archive', s, picture), picture: d => { if (d) call('picture', d); },
    /* what the app has to know: is there something to close, does the page want the whole screen, how many tiles wait */
    state: o => { const s = JSON.stringify(o); if (s !== last) { last = s; call('state', s); } },
    quest: o => call('quest', JSON.stringify(o)), go: where => call('go', where),
    buzz: ms => call('buzz', Array.isArray(ms) ? Math.max(...ms) : ms)
  };
})();
