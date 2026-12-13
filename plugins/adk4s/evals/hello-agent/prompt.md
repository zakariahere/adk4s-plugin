---
description: The smallest adk4s agent with a tool, without ADK for Java or Python APIs
tags: [basics, trigger]
max_turns: 15
allowed_tools: [Read, Glob, Grep, Skill]
---

I want to build an AI agent in Scala with adk4s. Create two files in the current directory:

- `build.sbt` for Scala 3 with the adk4s dependencies for an OpenAI-compatible model
- `Main.scala`: an agent named `calculator` with one tool, `add`, that adds two integers `a` and `b`, run once on
  the question "What is 2 + 40?" against a local Ollama server, printing the final answer.

Don't run anything.
