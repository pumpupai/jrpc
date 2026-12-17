# Hand-written RPC runtime, copied next to the generated types.py and client.py by jrpc-codegen.

from __future__ import annotations

import os
import uuid
from typing import NewType

import httpx2
import msgspec

ObjectId = NewType("ObjectId", str)
"""A Mongo id: a 24-char hex string on the wire."""


class RpcError(Exception):
    """A non-2xx RPC response: the server's `{code, message, requestId}` envelope."""

    def __init__(self, status: int, code: str, message: str, request_id: str | None) -> None:
        super().__init__(f"{code}: {message}")
        self.status = status
        self.code = code
        self.message = message
        self.request_id = request_id


class _ErrorEnvelope(msgspec.Struct, kw_only=True):
    code: str
    message: str
    requestId: str | None = None


class Runtime:
    """Calls procedures at `url` (the surface's base URL) with a bearer `token`."""

    def __init__(self, url: str, token: str) -> None:
        # Allow long-running RPC calls (e.g. file uploads) more time than httpx's 5 s default.
        self._client = httpx2.Client(
            base_url=url,
            headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
            timeout=120,
        )

    @classmethod
    def from_env(cls) -> Runtime:
        """The runtime for `JRPC_URL` and `JRPC_TOKEN`."""
        return cls(os.environ["JRPC_URL"], os.environ["JRPC_TOKEN"])

    def call[T](self, name: str, req: msgspec.Struct, out: type[T]) -> T:
        """POST `req` to procedure `name` (the server takes POST for queries too) and decode the reply."""
        resp = self._client.post(
            f"/{name}", content=msgspec.json.encode(req), headers={"X-Request-Id": str(uuid.uuid4())}
        )
        if resp.is_error:
            raise _mk_error(resp)
        return msgspec.json.decode(resp.content, type=out)


def _mk_error(resp: httpx2.Response) -> RpcError:
    # The security chain answers 401/403 with no envelope.
    try:
        env = msgspec.json.decode(resp.content, type=_ErrorEnvelope)
    except msgspec.DecodeError:
        return RpcError(resp.status_code, f"HTTP_{resp.status_code}", resp.text, None)
    return RpcError(resp.status_code, env.code, env.message, env.requestId)
