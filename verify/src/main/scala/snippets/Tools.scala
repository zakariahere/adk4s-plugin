package snippets

import adk4s.agents.ReadonlyContext
import adk4s.events.Event
import adk4s.runner.Runner
import adk4s.tools.{BaseTool, BaseToolset, FunctionTool}
import adk4s.types.{Content, Part, Role, Schema}
import cats.effect.IO
import io.circe.syntax._
import io.circe.{Decoder, Json, JsonObject}

object Tools {

  // snip:start context
  final case class Add(item: String)
  implicit val addDecoder: Decoder[Add] = Decoder.forProduct1("item")(Add.apply)

  // withContext: the tool reads and writes session state; its writes land in the tool's event.
  val addToCart: FunctionTool =
    FunctionTool.withContext[Add, Json](
      "add_to_cart",
      "Adds an item to the user's cart. Use it when the user asks to buy something.",
      Schema.obj("item" -> Schema.string("The item's name"))("item")
    ) { (a, ctx) =>
      for {
        cart <- ctx.state.getAs[List[String]]("user:cart") // user: keys follow the user across sessions
        next = cart.getOrElse(Nil) :+ a.item
        _ <- ctx.state.set("user:cart", next)
      } yield Json.obj("cart" -> next.asJson)
    }
  // snip:end

  // snip:start steering
  val handOff: FunctionTool =
    FunctionTool.raw("escalate_to_human", "Hands the conversation to a human. Use it when the user is upset.") { (_, ctx) =>
      ctx.transferToAgent("human_desk").as(JsonObject("status" -> "handed over".asJson))
    }

  val approve: FunctionTool =
    FunctionTool.raw("approve", "Approves the draft. Use it when the draft needs no more changes.") { (_, ctx) =>
      ctx.escalate.as(JsonObject.empty) // stops the enclosing LoopAgent, as ExitLoopTool.tool does
    }

  val report: FunctionTool =
    FunctionTool.raw("show_report", "Shows the monthly report to the user as is.") { (_, ctx) =>
      ctx.skipSummarization.as(JsonObject("report" -> "...".asJson)) // the turn ends on this result
    }
  // snip:end

  // snip:start long-running
  // Returns at once with "pending"; the real answer comes later, as a function response the app sends.
  val askManager: FunctionTool =
    FunctionTool
      .raw("ask_manager", "Asks a manager to approve a refund. The answer arrives later.", Schema.obj("amount" -> Schema.number("Euros"))("amount")) {
        (_, _) => IO.pure(JsonObject("status" -> "pending".asJson))
      }
      .asLongRunning

  def managerAnswered(runner: Runner, sessionId: String, callId: String, approved: Boolean): IO[List[Event]] =
    runner.run(
      "user-1",
      sessionId,
      Content(Role.User, Part.functionResponse("ask_manager", JsonObject("approved" -> approved.asJson), Some(callId)))
    )
  // snip:end

  // snip:start toolset
  // A toolset picks its tools for each model call, here from the session's state.
  final class AdminTools(admin: List[BaseTool]) extends BaseToolset {
    def getTools(ctx: ReadonlyContext): IO[List[BaseTool]] =
      ctx.currentState.map(state => if (state.get("user:role").contains(Json.fromString("admin"))) admin else Nil)
  }
  // snip:end
}
