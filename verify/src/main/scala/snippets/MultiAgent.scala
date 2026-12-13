package snippets

import adk4s.agents.{LlmAgent, LoopAgent, ParallelAgent, SequentialAgent}
import adk4s.models.BaseLlm
import adk4s.tools.{AgentTool, ExitLoopTool}

object MultiAgent {

  // snip:start transfer
  def helpDesk(llm: BaseLlm): LlmAgent = {
    val billing = LlmAgent(
      "billing",
      description = "Answers invoice and payment questions.", // what the router reads to choose
      instruction = "Answer billing questions. For anything else, transfer back to help_desk."
    )
    val tech = LlmAgent(
      "tech",
      description = "Fixes login and app problems.",
      instruction = "Solve technical problems step by step."
    )
    LlmAgent(
      "help_desk",
      model = Some(llm), // sub-agents without a model use the closest ancestor's
      instruction = "Greet the user and route them to the right specialist.",
      subAgents = List(billing, tech)
    )
  }
  // snip:end

  // snip:start agent-tool
  def desk(llm: BaseLlm): LlmAgent = {
    // Runs as a tool, outside the caller's tree, so it needs its own model.
    val translator = LlmAgent(
      "translator",
      model = Some(llm),
      description = "Translates a text to French.",
      instruction = "Translate to French. Reply with the translation only."
    )
    LlmAgent("desk", model = Some(llm), instruction = "Help the user. Use translator for French.", tools = List(AgentTool(translator)))
  }
  // snip:end

  // snip:start workflows
  def analysis(llm: BaseLlm): SequentialAgent = {
    val research = ParallelAgent(
      "research", // each child runs in its own branch and does not see the other's replies
      List(
        LlmAgent("pros", model = Some(llm), instruction = "List 3 pros of {topic}.", outputKey = Some("pros")),
        LlmAgent("cons", model = Some(llm), instruction = "List 3 cons of {topic}.", outputKey = Some("cons"))
      )
    )
    val refine = LoopAgent(
      "refine",
      List(
        LlmAgent(
          "editor",
          model = Some(llm),
          instruction = "Improve the summary {summary?} using {pros} and {cons}. Call exit_loop once it is good.",
          tools = List(ExitLoopTool.tool),
          outputKey = Some("summary")
        )
      ),
      maxIterations = Some(3)
    )
    SequentialAgent("analysis", List(research, refine))
  }
  // snip:end
}
