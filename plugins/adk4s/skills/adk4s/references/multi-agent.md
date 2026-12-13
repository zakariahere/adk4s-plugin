# Multi-agent systems

Imports used here: `adk4s.agents.{LlmAgent, LoopAgent, ParallelAgent, SequentialAgent}`,
`adk4s.models.BaseLlm`, `adk4s.tools.{AgentTool, ExitLoopTool}`.

Three ways to combine agents, as in ADK:

| Pattern | Who keeps the conversation | Use it when |
|---|---|---|
| `subAgents` + transfer | the agent transferred to, for the next messages too | specialists that talk to the user |
| `AgentTool(agent)` | the caller; the agent's answer is a tool result | a helper that does one job and reports back |
| `SequentialAgent`, `ParallelAgent`, `LoopAgent` | nobody: a fixed workflow | pipelines, fan-out, refine-until-good |

## Sub-agents and transfer

<!-- snip: MultiAgent.scala#transfer -->
```scala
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
```

- An `LlmAgent` with sub-agents gets the `transfer_to_agent` tool and a list of the agents it may hand over to:
  its sub-agents, its parent and its peers. `disallowTransferToParent` and `disallowTransferToPeers` narrow it.
  A name outside that list is refused with an error response.
- The router chooses from each agent's **`description`**: write it as "what this agent handles".
- The next user message goes to the agent that answered last, as long as it can hand the conversation back up
  to the root. Tell a specialist to "transfer back to <parent>" for anything else.
- The agent that takes over sees the earlier turns of other agents retold as context.

## Agents as tools

<!-- snip: MultiAgent.scala#agent-tool -->
```scala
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
```

The agent runs in a session of its own, seeded with the caller's state; its state changes are copied back. The
tool takes `{"request": "..."}` (or the agent's `inputSchema`), and returns `{"result": text}` (or the parsed
`outputSchema`). `AgentTool(agent, skipSummarization = true)` ends the caller's turn on that result. Its model
calls count in the caller's `maxLlmCalls`.

## Workflows

<!-- snip: MultiAgent.scala#workflows -->
```scala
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
```

- `SequentialAgent` runs its children in order; they pass results through state (`outputKey` and `{key}`).
- `ParallelAgent` runs its children at the same time, each in its own branch: they do not see each other's
  replies. Give each a distinct `outputKey`.
- `LoopAgent` repeats its children until one escalates (`ExitLoopTool.tool`, or `ctx.escalate` in a tool) or
  `maxIterations` is reached. Always set `maxIterations`.
- Workflow agents have no model: each `LlmAgent` inside needs one, from itself or an `LlmAgent` ancestor.
