# MCP tools (`adk4s-mcp`)

Imports used here: `adk4s.agents.LlmAgent`, `adk4s.mcp.{CallToolResultMapper, McpToolset}`,
`adk4s.models.BaseLlm`, `adk4s.tools.BaseToolset`, `cats.effect.{IO, Resource}`,
`org.http4s.headers.Authorization`, `org.http4s.implicits._`, `org.http4s.{AuthScheme, Credentials, Headers}`,
`whiskers.Implementation`, `whiskers.client.{ClientTransport, McpClient}`, `whiskers.server.McpServer`.

`McpToolset` turns the tools of an MCP server into ADK tools, through
[whiskers](https://github.com/zakariahere/whiskers): MCP 2026-07-28, and 2025 servers through its client. It is a
`BaseToolset`: pass it in `toolsets`. The tool list is read for each model call (whiskers caches it as long as
the server allows), so tools the server adds show up on the next turn.

## Over stdio

<!-- snip: Mcp.scala#stdio -->
```scala
// Launches the server and speaks MCP over its stdin and stdout; releasing the resource stops it.
def librarian(llm: BaseLlm): Resource[IO, LlmAgent] =
  McpToolset.stdio("java", List("-jar", "notes-server.jar")).map { notes =>
    LlmAgent("librarian", model = Some(llm), instruction = "Answer from the user's notes.", toolsets = List(notes))
  }
```

## Over HTTP

<!-- snip: Mcp.scala#http -->
```scala
val remote: Resource[IO, McpToolset] = McpToolset.http(uri"http://127.0.0.1:8080/mcp")

def authed(token: String): Resource[IO, McpToolset] = // the token comes from the environment, never the code
  McpToolset.http(uri"https://mcp.example.com/mcp", Headers(Authorization(Credentials.Token(AuthScheme.Bearer, token))))
```

## What the model sees

<!-- snip: Mcp.scala#shaping -->
```scala
def shaped(fx: McpToolset, files: McpToolset): List[BaseToolset] =
  List(
    fx.withToolFilter("convert", "list_rates").withToolNamePrefix("fx"), // the model sees fx_convert, fx_list_rates
    files
      .withToolPredicate((tool, _) => tool.annotations.exists(_.readOnlyHint.contains(true)))
      .withResultMapper(CallToolResultMapper.structured) // structuredContent instead of text_output
  )
```

- Results reach the model as upstream ADK shapes them: `{"text_output": [...]}` (each text parsed as JSON when it
  is a JSON object), or `{"error": "Tool execution failed. Details: ..."}` when the server sets `isError`.
- `CallToolResultMapper.structured` returns the server's `structuredContent`; `fullResult` returns the whole MCP
  result.
- A protocol error (`McpException`, such as an unknown tool) fails the call: handle it with
  `onToolErrorCallbacks` if the agent should carry on.

## Your own client

<!-- snip: Mcp.scala#client -->
```scala
// Your own whiskers client: OAuth, an InputHandler for the server's questions, or an in-memory server in tests.
def inMemory(server: McpServer[IO]): IO[McpToolset] =
  McpClient(ClientTransport.local(server), Implementation("my-app", "1.0.0")).map(McpToolset(_))
```

Use it for OAuth (`WhiskersEmber.oauthClient`), for servers that ask the user questions (an `InputHandler` on the
client), and in tests (`ClientTransport.local`, no process and no port). The whiskers skill documents the client.
