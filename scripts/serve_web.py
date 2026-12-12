"""Serves web/ locally with the same cross-origin isolation headers as web/_headers,
so the engine gets threads the way it will on Cloudflare Pages.

    python scripts/serve_web.py [port]      # default 8000, then open http://localhost:8000
"""
import functools
import http.server
import pathlib
import sys

WEB = pathlib.Path(__file__).resolve().parent.parent / "web"


class Isolated(http.server.SimpleHTTPRequestHandler):
    extensions_map = {**http.server.SimpleHTTPRequestHandler.extensions_map, ".wasm": "application/wasm",
                      ".js": "text/javascript"}

    def end_headers(self):
        self.send_header("Cross-Origin-Opener-Policy", "same-origin")
        self.send_header("Cross-Origin-Embedder-Policy", "require-corp")
        self.send_header("Cache-Control", "no-store")
        super().end_headers()


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8000
    handler = functools.partial(Isolated, directory=str(WEB))
    print(f"serving {WEB} on http://localhost:{port}", flush=True)
    http.server.ThreadingHTTPServer(("127.0.0.1", port), handler).serve_forever()
