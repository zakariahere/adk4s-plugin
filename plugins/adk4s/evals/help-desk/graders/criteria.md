---
type: llm
---

Look at HelpDesk.scala and HelpDeskSuite.scala.
PASS if: `billing` and `tech` are `subAgents` of `help_desk`, each with a `description` saying what it handles;
the specialists either omit `model` (they inherit it) or receive the same one; `translator` is wrapped in
`AgentTool(...)` in `help_desk`'s `tools` **and has its own `model = Some(...)`**; the test uses `ScriptedLlm` with
`Replies.transfer("billing")`, runs two messages in the same session, and asserts that the first turn transfers to
`billing` and that the second turn's events are authored by `billing`.
FAIL if `translator` has no model, if it is also listed as a sub-agent, if the test calls a real model, or if the
code uses ADK for Java or Python APIs.
