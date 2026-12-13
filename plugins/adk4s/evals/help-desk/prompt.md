---
description: A router with specialists, an agent used as a tool, and scripted tests
tags: [multi-agent]
max_turns: 25
allowed_tools: [Read, Glob, Grep, Skill]
---

With adk4s in Scala 3, create two files in the current directory (no `src/` folders). First `HelpDesk.scala`: a `help_desk` agent that routes users to two specialists,
`billing` and `tech`, and that can also call a `translator` agent as a tool to translate replies to French.
The model is a `BaseLlm` passed in. Then `HelpDeskSuite.scala`, with a munit-cats-effect test that checks,
without any network, that a billing question is transferred to `billing` and that the next message goes straight
to `billing`. Don't run anything.
