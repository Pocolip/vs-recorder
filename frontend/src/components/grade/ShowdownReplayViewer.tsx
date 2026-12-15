import { useEffect, useMemo, useRef } from "react";
import { TO_VIEWER, viewerDocument, viewerMessage } from "./viewerFrame";

interface ShowdownReplayViewerProps {
  /** The battle's log text (the replay JSON's `log`). */
  log: string;
  /** The viewer's current turn: -1 before it starts, 0 at team preview, then each turn. */
  onTurn: (turn: number) => void;
  /** Set to seek the viewer; `nonce` repeats a seek to the same turn. Held until the viewer is up. */
  seek?: { turn: number; nonce: number } | null;
  className?: string;
}

/**
 * Showdown's replay viewer in a frame, following its turn.
 *
 * The frame is sandboxed without same-origin access: Showdown's scripts, loaded from its
 * site, run in an opaque origin and can never read this app's storage or session. The
 * page and the frame only exchange turn numbers.
 */
export default function ShowdownReplayViewer({ log, onTurn, seek, className }: ShowdownReplayViewerProps) {
  const frame = useRef<HTMLIFrameElement>(null);
  const srcDoc = useMemo(() => viewerDocument(log), [log]);
  const onTurnRef = useRef(onTurn);
  onTurnRef.current = onTurn;
  const ready = useRef(false);
  const pendingSeek = useRef<number | null>(null);

  const send = (turn: number) => {
    frame.current?.contentWindow?.postMessage({ source: TO_VIEWER, type: "seek", turn }, "*");
  };

  useEffect(() => {
    ready.current = false;
    const onMessage = (event: MessageEvent) => {
      // Only this frame's messages: other frames could send anything.
      if (!frame.current || event.source !== frame.current.contentWindow) return;
      const message = viewerMessage(event.data);
      if (message?.type === "ready") {
        ready.current = true;
        if (pendingSeek.current != null) {
          send(pendingSeek.current);
          pendingSeek.current = null;
        }
      } else if (message?.type === "turn") {
        onTurnRef.current(message.turn);
      }
    };
    window.addEventListener("message", onMessage);
    return () => window.removeEventListener("message", onMessage);
  }, [srcDoc]);

  useEffect(() => {
    if (!seek) return;
    if (ready.current) send(seek.turn);
    else pendingSeek.current = seek.turn;
  }, [seek]);

  return (
    <iframe
      ref={frame}
      title="Replay"
      sandbox="allow-scripts"
      srcDoc={srcDoc}
      className={className ?? "h-[560px] w-full rounded-xl border border-gray-200 bg-white dark:border-gray-700"}
    />
  );
}
