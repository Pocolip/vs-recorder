import { describe, expect, it } from "vitest";
import { viewerDocument, viewerMessage } from "./viewerFrame";

describe("ShowdownReplayViewer", () => {
  it("embeds the log so it can't close its script element", () => {
    const html = viewerDocument("|c|user|</script><script>alert(1)</script>\n|turn|1");
    const data = html.slice(html.indexOf('class="battle-log-data">'), html.indexOf("replay-embed.js"));
    expect(data).not.toContain("</script><script>alert");
    // replay-embed.js turns \/ back into /.
    expect(data).toContain("<\\/script><script>alert(1)<\\/script>");
    expect(html).toContain('src="https://play.pokemonshowdown.com/js/replay-embed.js"');
  });

  it("reads only the viewer's own messages", () => {
    expect(viewerMessage({ source: "vsr-replay-viewer", type: "turn", turn: 3 })).toEqual({ type: "turn", turn: 3 });
    expect(viewerMessage({ source: "vsr-replay-viewer", type: "ready" })).toEqual({ type: "ready" });
    expect(viewerMessage({ source: "vsr-replay-viewer", type: "turn", turn: "3" })).toBeNull();
    expect(viewerMessage({ source: "elsewhere", type: "turn", turn: 3 })).toBeNull();
    expect(viewerMessage("turn 3")).toBeNull();
  });
});
