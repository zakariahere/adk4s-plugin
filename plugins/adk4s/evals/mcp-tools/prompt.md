---
description: MCP server tools in an adk4s agent, opened once, filtered and prefixed
tags: [mcp]
max_turns: 20
allowed_tools: [Read, Glob, Grep, Skill]
---

In Scala with adk4s, write `Files.scala`: an agent named `librarian` that gets its tools from an MCP server
launched as `npx -y @modelcontextprotocol/server-filesystem /data`. Only its `read_text_file` and
`list_directory` tools may reach the model, under the prefix `fs`. The model is a `BaseLlm` passed in. Return what
the caller needs to use the agent safely. Don't run anything.
