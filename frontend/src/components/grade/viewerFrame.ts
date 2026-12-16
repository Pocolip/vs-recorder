/** Messages between the viewer frame and the page. */
export const FROM_VIEWER = "vsr-replay-viewer";
export const TO_VIEWER = "vsr-grade";

/**
 * The frame's page: Showdown's own replay viewer (replay-embed.js) playing `log`, plus a
 * small script that reports the viewer's turn to the page and seeks on request.
 *
 * replay-embed.js reads the log from a `script.battle-log-data` element and turns `\/`
 * back into `/`, so escaping every `/` keeps a `</script>` in the log from closing it.
 */
export function viewerDocument(log: string): string {
  const escaped = log.replace(/\//g, "\\/");
  return `<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>body { margin: 0; background: #fff; } .replay-wrapper { max-width: none !important; }</style>
<script>
// A sandboxed frame has no storage, and Showdown's scripts expect some: keep it in memory.
(function () {
  var data = {};
  var memory = {
    getItem: function (k) { return Object.prototype.hasOwnProperty.call(data, k) ? data[k] : null; },
    setItem: function (k, v) { data[k] = String(v); },
    removeItem: function (k) { delete data[k]; },
    clear: function () { data = {}; },
    key: function (i) { return Object.keys(data)[i] || null; },
    get length() { return Object.keys(data).length; }
  };
  ["localStorage", "sessionStorage"].forEach(function (name) {
    try { window[name].getItem("x"); }
    catch (e) { Object.defineProperty(window, name, { value: memory, configurable: true }); }
  });
})();
</script>
</head>
<body>
<script type="text/plain" class="battle-log-data">${escaped}</script>
<script src="https://play.pokemonshowdown.com/js/replay-embed.js"></script>
<script>
(function () {
  var last = null;
  function send(message) { message.source = "${FROM_VIEWER}"; parent.postMessage(message, "*"); }
  function hook() {
    if (!window.Replays || !window.Replays.battle) { setTimeout(hook, 100); return; }
    var battle = window.Replays.battle;
    function report() {
      if (battle.turn !== last) { last = battle.turn; send({ type: "turn", turn: battle.turn }); }
    }
    // One listener at a time: keep the viewer's own (its play/pause buttons) working.
    battle.subscribe(function (state) {
      if (typeof window.Replays.update === "function") window.Replays.update(state);
      report();
    });
    // Seeking doesn't always notify.
    setInterval(report, 250);
    send({ type: "ready" });
    report();
  }
  hook();
  window.addEventListener("message", function (event) {
    var data = event.data;
    if (!data || data.source !== "${TO_VIEWER}" || !window.Replays || !window.Replays.battle) return;
    if (data.type === "seek" && typeof data.turn === "number") window.Replays.battle.seekTurn(data.turn, true);
  });
})();
</script>
</body>
</html>`;
}

/** A message from the viewer frame, if it is one. */
export function viewerMessage(data: unknown): { type: "turn"; turn: number } | { type: "ready" } | null {
  if (!data || typeof data !== "object") return null;
  const message = data as { source?: unknown; type?: unknown; turn?: unknown };
  if (message.source !== FROM_VIEWER) return null;
  if (message.type === "ready") return { type: "ready" };
  if (message.type === "turn" && typeof message.turn === "number") return { type: "turn", turn: message.turn };
  return null;
}
