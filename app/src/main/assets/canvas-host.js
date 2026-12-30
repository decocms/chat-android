// chat.doc-canvas: the page side of the Canvas pane (features/docs/CanvasPane.kt). canvas-editor.js (decocms/chat
// web/features/canvas/bundle.ts, tools/canvas-editor) draws the board; this file gives it the app's socket and tells
// the app its state. The page can't put the person's Bearer on a WebSocket, so the socket is the app's (window.decoWs,
// DocSocketBridge), the same bridge as doc-editor.js (tools/doc-editor/entry.js has the same AppSocket).
(() => {
  const sockets = new Map();
  let next = 1;
  const encode = (bytes) => {
    let s = "";
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  };
  const decode = (text) => {
    const s = atob(text), out = new Uint8Array(s.length);
    for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
    return out;
  };

  /** A WebSocket whose bytes go through the app, for y-websocket's WebSocketPolyfill. */
  class AppSocket {
    static CONNECTING = 0;
    static OPEN = 1;
    static CLOSING = 2;
    static CLOSED = 3;
    CONNECTING = 0;
    OPEN = 1;
    CLOSING = 2;
    CLOSED = 3;
    constructor(url) {
      this.id = next++;
      this.url = url;
      this.readyState = 0;
      this.binaryType = "arraybuffer";
      this.onopen = this.onmessage = this.onclose = this.onerror = null;
      sockets.set(this.id, this);
      window.decoWs.open(this.id, url);
    }
    send(data) {
      if (this.readyState !== 1) return;
      window.decoWs.send(this.id, encode(data instanceof Uint8Array ? data : new Uint8Array(data)));
    }
    close() {
      if (this.readyState >= 2) return;
      this.readyState = 2;
      window.decoWs.close(this.id);
    }
  }

  window.__decoWs = {
    open(id) {
      const s = sockets.get(id);
      if (!s) return;
      s.readyState = 1;
      s.onopen && s.onopen({});
    },
    message(id, data) {
      const s = sockets.get(id);
      if (s && s.readyState === 1) s.onmessage && s.onmessage({ data: decode(data).buffer });
    },
    close(id, code) {
      const s = sockets.get(id);
      if (!s) return;
      sockets.delete(id);
      s.readyState = 3;
      if (code >= 4000 || code === 1006) s.onerror && s.onerror({});
      s.onclose && s.onclose({ code, reason: "" });
    },
  };

  /** The board the app drives (setTool, zoomBy, fit, undo, redo, deleteSelection). */
  window.canvas = null;
  window.decoCanvasHost = {
    /** { url, room, by, name, color, label }: the rest is the app's. */
    mount(o) {
      const app = window.decoCanvasApp;
      window.canvas = window.decoCanvas.mount({
        ...o,
        WebSocketPolyfill: AppSocket,
        onState: (s) => app.state(JSON.stringify(s)),
        onStatus: (s) => app.status(s),
        onDenied: () => app.denied(),
      });
    },
  };
})();
