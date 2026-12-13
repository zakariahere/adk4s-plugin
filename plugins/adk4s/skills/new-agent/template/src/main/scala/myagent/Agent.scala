package myagent

import adk4s.agents.LlmAgent
import adk4s.models.BaseLlm
import cats.effect.IO

import java.time.Instant

/** The agent, independent of the model and of how it is run, so that tests pass a ScriptedLlm. */
object Agent:

  def apply(llm: BaseLlm, now: IO[Instant] = IO.realTimeInstant): LlmAgent =
    LlmAgent(
      "assistant",
      model = Some(llm),
      description = "A helpful assistant.",
      instruction =
        """You are a concise, friendly assistant.
          |Use current_time whenever the user asks about the time or the date; never guess it.""".stripMargin,
      tools = Tools.all(now)
    )
