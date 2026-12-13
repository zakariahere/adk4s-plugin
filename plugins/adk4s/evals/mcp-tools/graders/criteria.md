---
type: llm
focus: { source: file, path: Files.scala }
---

PASS if Files.scala opens the server with `McpToolset.stdio("npx", List("-y",
"@modelcontextprotocol/server-filesystem", "/data"))` and returns a `Resource` (for example
`Resource[IO, LlmAgent]`) so the server process lives as long as the agent is used and stops on release; restricts
it with `.withToolFilter("read_text_file", "list_directory")` and `.withToolNamePrefix("fs")`; and passes the
toolset in the agent's `toolsets`.
FAIL if it calls `.allocated` without releasing, opens the toolset per call, uses the official Java MCP SDK or ADK
for Java's `McpToolset` API, or invents methods.
