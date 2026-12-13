package snippets

import adk4s.agents.LlmAgent
import adk4s.mcp.{CallToolResultMapper, McpToolset}
import adk4s.models.BaseLlm
import adk4s.tools.BaseToolset
import cats.effect.{IO, Resource}
import org.http4s.headers.Authorization
import org.http4s.implicits._
import org.http4s.{AuthScheme, Credentials, Headers}
import whiskers.Implementation
import whiskers.client.{ClientTransport, McpClient}
import whiskers.server.McpServer

object Mcp {

  // snip:start stdio
  // Launches the server and speaks MCP over its stdin and stdout; releasing the resource stops it.
  def librarian(llm: BaseLlm): Resource[IO, LlmAgent] =
    McpToolset.stdio("java", List("-jar", "notes-server.jar")).map { notes =>
      LlmAgent("librarian", model = Some(llm), instruction = "Answer from the user's notes.", toolsets = List(notes))
    }
  // snip:end

  // snip:start http
  val remote: Resource[IO, McpToolset] = McpToolset.http(uri"http://127.0.0.1:8080/mcp")

  def authed(token: String): Resource[IO, McpToolset] = // the token comes from the environment, never the code
    McpToolset.http(uri"https://mcp.example.com/mcp", Headers(Authorization(Credentials.Token(AuthScheme.Bearer, token))))
  // snip:end

  // snip:start shaping
  def shaped(fx: McpToolset, files: McpToolset): List[BaseToolset] =
    List(
      fx.withToolFilter("convert", "list_rates").withToolNamePrefix("fx"), // the model sees fx_convert, fx_list_rates
      files
        .withToolPredicate((tool, _) => tool.annotations.exists(_.readOnlyHint.contains(true)))
        .withResultMapper(CallToolResultMapper.structured) // structuredContent instead of text_output
    )
  // snip:end

  // snip:start client
  // Your own whiskers client: OAuth, an InputHandler for the server's questions, or an in-memory server in tests.
  def inMemory(server: McpServer[IO]): IO[McpToolset] =
    McpClient(ClientTransport.local(server), Implementation("my-app", "1.0.0")).map(McpToolset(_))
  // snip:end
}
