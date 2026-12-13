---
name: new-agent
description: Scaffold and build a new AI agent in Scala with adk4s (Google's Agent Development Kit on Cats Effect and fs2), end to end, from an empty folder to a tested sbt project with typed tools, scripted-model tests and a console chat against any OpenAI-compatible model. Use when the user wants to start, create or bootstrap a new agent or multi-agent system in Scala with adk4s.
argument-hint: "[what the agent should do]"
---

# New adk4s agent

Build the agent the user described in `$ARGUMENTS`. Load the `adk4s` skill first: it holds the API rules, and its
references (`tools.md`, `multi-agent.md`, `models.md`, `testing.md`) hold compiled examples. Do not write adk4s
code from memory, and do not borrow from ADK for Java or Python.

The phases below happen in order. Stop at each **checkpoint**.

## 1. Pin down the agent

Ask only for what you cannot infer, and keep it to one short round:

- **The job**, and the **tools** it needs: what each reads or changes. Mark every side effect (writes, messages,
  money); a side effect the user must approve is a long-running tool or a before-tool callback that asks first.
- **One agent or several**: specialists that talk to the user (sub-agents with transfer), helpers that report back
  (`AgentTool`), or a fixed workflow (`SequentialAgent`, `ParallelAgent`, `LoopAgent`). Start with one agent unless
  the job clearly splits.
- **The model**: any OpenAI-compatible server (OpenAI, Ollama, LM Studio, llama-server, vLLM, OpenRouter). Claude
  through `adk4s-anthropic` needs Scala 2.13 (the template is Scala 3).
- **Extras**: MCP servers as tools (`adk4s-mcp`), tracing (`references/tracing.md`).

## 2. Check adk4s is available

adk4s is not on Maven Central. Look for `~/.ivy2/local/io.github.zakariahere/adk4s-core_3`. If it is missing, ask
before building it, then:

```
git clone https://github.com/zakariahere/adk4s && cd adk4s && sbt +publishLocal
```

## 3. Scaffold

The template is the `template/` folder next to this SKILL.md, a complete sbt project that CI tests against adk4s
0.1.0-SNAPSHOT:

```
template/
  build.sbt                                 adk4s-core + adk4s-openai, testkit + munit-cats-effect, Scala 3.3.8
  project/build.properties                  sbt 1.13.1
  src/main/scala/myagent/Tools.scala        typed tools (one example: current_time, with an injectable clock)
  src/main/scala/myagent/Agent.scala        the agent, built from a BaseLlm: independent of the model
  src/main/scala/myagent/Main.scala         console chat; the model comes from OPENAI_* variables
  src/test/scala/myagent/AgentSuite.scala   ScriptedLlm tests: no network, no key
```

1. Copy it into the target folder, without `target/` folders. Never overwrite existing files; if the folder is
   not empty, ask first.
2. Rename `name := "my-agent"`, the `appName` in `Main`, and, if the user wants it, the `myagent` package (also in
   `mainClass`).
3. Run `sbt test` once **before changing anything**, to prove the toolchain works (JDK 17+, sbt, adk4s published
   locally). The template's 4 tests must pass.

**Checkpoint:** if the build fails here, fix the environment before writing any agent code.

## 4. Tools first

For each tool, in `Tools.scala` (split into more files when there are many):

- an argument case class with `derives Decoder`, and a schema built with `Schema` that describes every field whose
  format is not obvious (units, ids, ISO dates, enums);
- a `snake_case` name and a description that says what the tool does **and when to use it**, naming side effects;
- the work behind a small trait (`trait Orders { def place(o: Order): IO[OrderId] }`) that `Agent` receives, so
  tests pass a `Ref`-backed fake;
- failures the model should react to as a JSON result with an `error` field, not exceptions; exceptions fail the
  run unless an `onToolErrorCallbacks` entry handles them;
- state the next turns need through `FunctionTool.withContext` and `ctx.state` (`user:` keys for what follows the
  user across sessions).

Delete `current_time` unless the agent needs it.

## 5. The agent

In `Agent.scala`: the instruction says who the agent is, what it must and must not do, and when to use each tool.
Use `{key}` templates for state, `{key?}` when it may be missing. For several agents, give each a `description`
that says what it handles, give sub-agents no model (they use their parent's), and give every agent behind an
`AgentTool` its own model. Bound every `LoopAgent` with `maxIterations`.

## 6. Tests before models

In `AgentSuite.scala`, with `ScriptedLlm` (`references/testing.md`), cover at least:

- the tools offered and the instruction sent (`llm.requests`);
- each tool's happy path, asserting the events **and** the fake store's state or the session state;
- bad arguments and failures, which come back to the model as errors;
- for several agents: who answers, after a transfer and on the next message;
- for workflows: the state each step leaves for the next, and that loops stop.

Run `sbt test` until it passes.

**Checkpoint:** show the user the agents, their tools (names, descriptions, side effects) and the test results.

## 7. Try it on a real model

`Main` reads `OPENAI_BASE_URL`, `OPENAI_API_KEY` and `OPENAI_MODEL`. Give the user a command for their shell, for
example with Ollama:

```
OPENAI_BASE_URL=http://localhost:11434/v1 OPENAI_MODEL=qwen3:8b sbt run
```

Small local models call tools poorly; when the agent misbehaves, try a larger model before rewriting the
instructions. Keys stay in the environment, never in the code or the repository.

## 8. Wrap up

- Run the `adk4s-reviewer` agent over the project and fix what it reports.
- Tell the user how to test it, how to run it on their model, and what each tool may change.
