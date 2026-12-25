import asyncio
import json
from contextlib import AsyncExitStack
from datetime import timedelta
from urllib.parse import urlparse

from django.conf import settings
import httpx
from mcp import ClientSession
from mcp.client.streamable_http import streamablehttp_client
from mcp.shared.exceptions import McpError

from .tools import MCP_TOOL_ORDER


class MospiMCPError(Exception):
    """Raised when MoSPI cannot complete an MCP operation."""


def _server_url():
    url = getattr(settings, "MOSPI_MCP_SERVER_URL", "https://mcp.mospi.gov.in/")
    parsed = urlparse(url)
    if parsed.scheme != "https" and not (
        parsed.scheme == "http" and parsed.hostname in {"localhost", "127.0.0.1", "::1"}
    ):
        raise MospiMCPError("MoSPI MCP URL must use HTTPS.")
    if not parsed.netloc:
        raise MospiMCPError("MoSPI MCP URL is invalid.")
    return url


class MospiMCPClient:
    """Short-lived, reusable client for the MoSPI Streamable HTTP endpoint."""

    def __init__(self):
        self.timeout = int(getattr(settings, "MOSPI_MCP_TIMEOUT_SECONDS", 20))
        self._stack = AsyncExitStack()
        self._session = None
        self._tools = {}

    async def __aenter__(self):
        try:
            read_stream, write_stream, _ = await self._stack.enter_async_context(
                streamablehttp_client(
                    _server_url(),
                    timeout=timedelta(seconds=self.timeout),
                    sse_read_timeout=timedelta(seconds=self.timeout),
                )
            )
            self._session = await self._stack.enter_async_context(
                ClientSession(read_stream, write_stream)
            )
            await asyncio.wait_for(self._session.initialize(), timeout=self.timeout)
            tool_result = await asyncio.wait_for(
                self._session.list_tools(), timeout=self.timeout
            )
            self._tools = {tool.name: tool for tool in tool_result.tools}
            missing = set(MCP_TOOL_ORDER).difference(self._tools)
            if missing:
                raise MospiMCPError(
                    "MoSPI MCP server is missing expected tools: "
                    + ", ".join(sorted(missing))
                )
            return self
        except (McpError, httpx.HTTPError, OSError, asyncio.TimeoutError) as exc:
            await self._stack.aclose()
            raise MospiMCPError("Unable to connect to the MoSPI MCP service.") from exc

    async def __aexit__(self, exc_type, exc, traceback):
        await self._stack.aclose()

    def tool_schema(self, name):
        tool = self._tools.get(name)
        if tool is None:
            raise MospiMCPError("Requested tool is not available from MoSPI.")
        return tool.inputSchema

    async def call_tool(self, name, arguments):
        if name not in self._tools:
            raise MospiMCPError("Requested tool is not available from MoSPI.")
        try:
            response = await asyncio.wait_for(
                self._session.call_tool(name, arguments),
                timeout=self.timeout,
            )
        except (McpError, httpx.HTTPError, OSError, asyncio.TimeoutError) as exc:
            raise MospiMCPError("The MoSPI MCP request failed.") from exc

        if response.isError:
            message = "; ".join(
                item.text for item in response.content if getattr(item, "text", None)
            )
            raise MospiMCPError(message or "MoSPI returned an MCP tool error.")

        structured = getattr(response, "structuredContent", None)
        if structured is not None:
            return structured
        for item in response.content:
            text = getattr(item, "text", None)
            if text is not None:
                try:
                    return json.loads(text)
                except json.JSONDecodeError:
                    return {"message": text}
        return {}

