#!/usr/bin/env python3
"""OpenAI-compatible mock for local PoC: chat, stream, workflow, qwen-plus 500."""
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import sys


def _path(handler):
	return handler.path.split("?", 1)[0]


class Handler(BaseHTTPRequestHandler):
	def do_GET(self):
		if _path(self) in ("/", "/health", "/v1/models"):
			self._json(200, {
				"object": "list",
				"data": [
					{"id": "gpt-4o-mini", "object": "model"},
					{"id": "qwen-plus", "object": "model"},
					{"id": "qwen-turbo", "object": "model"},
				],
			})
			return
		self._json(404, {"error": {"message": "not found"}})

	def do_POST(self):
		length = int(self.headers.get("Content-Length") or 0)
		raw = self.rfile.read(length)
		path = _path(self)
		tenant = self.headers.get("x-litellm-customer-id") or self.headers.get("X-Tenant-Id") or ""
		user = self.headers.get("x-litellm-end-user-id") or self.headers.get("X-User-Id") or ""
		rid = self.headers.get("X-Request-Id") or ""
		try:
			payload = json.loads(raw.decode() or "{}")
		except json.JSONDecodeError:
			payload = {}
		model = payload.get("model") or "gpt-4o-mini"

		if path.rstrip("/").endswith("/v1/workflows/invoke"):
			self._json(200, {
				"event": "workflow_started",
				"poc": True,
				"tenant": tenant,
				"user": user,
				"requestId": rid,
			})
			return

		# LiteLLM fallback: qwen-plus 失败，切 qwen-turbo
		if model == "qwen-plus":
			self._json(500, {"error": {"message": "poc-forced-failure", "model": "qwen-plus"}})
			return

		if payload.get("stream"):
			self._stream(model, tenant, rid)
			return

		text = f"poc-ok model={model} tenant={tenant} user={user} requestId={rid}"
		self._json(200, {
			"id": "chatcmpl-poc",
			"object": "chat.completion",
			"model": model,
			"choices": [{
				"index": 0,
				"message": {"role": "assistant", "content": text},
				"finish_reason": "stop",
			}],
			"usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
		})

	def _stream(self, model, tenant, rid):
		self.send_response(200)
		self.send_header("Content-Type", "text/event-stream")
		self.send_header("Cache-Control", "no-cache")
		self.end_headers()
		parts = ["poc-", "stream-", "ok"]
		for part in parts:
			chunk = {
				"id": "chatcmpl-poc-stream",
				"object": "chat.completion.chunk",
				"model": model,
				"choices": [{"index": 0, "delta": {"content": part}, "finish_reason": None}],
			}
			self.wfile.write(("data: " + json.dumps(chunk) + "\n\n").encode())
			self.wfile.flush()
		self.wfile.write(b"data: [DONE]\n\n")
		self.wfile.flush()

	def log_message(self, fmt, *args):
		sys.stderr.write("mock-llm " + (fmt % args) + "\n")

	def _json(self, status, obj):
		data = json.dumps(obj).encode()
		self.send_response(status)
		self.send_header("Content-Type", "application/json")
		self.send_header("Content-Length", str(len(data)))
		self.end_headers()
		self.wfile.write(data)


if __name__ == "__main__":
	HTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
